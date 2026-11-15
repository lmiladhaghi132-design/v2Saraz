package com.v2ray.ang.core.auto.runtime

import java.io.ByteArrayOutputStream

/** Minimal protobuf + gRPC framing for Xray RoutingService. */
object GrpcCodec {
    fun varint(value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        var v = value
        while (v >= 0x80) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
        return out.toByteArray()
    }

    fun stringField(fieldNumber: Int, value: String): ByteArray {
        val bytes = value.toByteArray(Charsets.UTF_8)
        val out = ByteArrayOutputStream()
        out.write(varint(((fieldNumber shl 3) or 2).toLong()))
        out.write(varint(bytes.size.toLong()))
        out.write(bytes)
        return out.toByteArray()
    }

    fun overrideRequest(balancerTag: String, target: String): ByteArray =
        stringField(1, balancerTag) + stringField(2, target)

    fun balancerInfoRequest(tag: String): ByteArray = stringField(1, tag)

    fun frame(message: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(message.size + 5)
        out.write(0)
        out.write((message.size ushr 24) and 0xFF)
        out.write((message.size ushr 16) and 0xFF)
        out.write((message.size ushr 8) and 0xFF)
        out.write(message.size and 0xFF)
        out.write(message)
        return out.toByteArray()
    }

    fun unframe(body: ByteArray): List<ByteArray> {
        val out = ArrayList<ByteArray>()
        var i = 0
        while (i + 5 <= body.size) {
            if (body[i].toInt() != 0) break // compressed response unsupported
            val len = ((body[i + 1].toInt() and 0xFF) shl 24) or
                ((body[i + 2].toInt() and 0xFF) shl 16) or
                ((body[i + 3].toInt() and 0xFF) shl 8) or
                (body[i + 4].toInt() and 0xFF)
            if (len < 0 || i + 5 + len > body.size) break
            out.add(body.copyOfRange(i + 5, i + 5 + len))
            i += 5 + len
        }
        return out
    }

    /**
     * Decode GetBalancerInfoResponse exactly:
     * response.balancer (field 1) -> override (field 5) -> target (field 2).
     * Unknown fields are skipped safely. Returns null when the response has no override target.
     */
    fun balancerOverrideTarget(response: ByteArray): String? {
        val balancer = nestedField(response, 1) ?: return null
        val override = nestedField(balancer, 5) ?: return null
        return stringFieldValue(override, 2)
    }

    private fun nestedField(message: ByteArray, wantedField: Int): ByteArray? {
        var i = 0
        while (i < message.size) {
            val keyRead = readVarint(message, i) ?: return null
            val key = keyRead.first
            i = keyRead.second
            val fieldNo = (key ushr 3).toInt()
            val wire = (key and 7L).toInt()
            when (wire) {
                0 -> i = readVarint(message, i)?.second ?: return null
                1 -> {
                    if (i + 8 > message.size) return null
                    i += 8
                }
                2 -> {
                    val lenRead = readVarint(message, i) ?: return null
                    i = lenRead.second
                    val len = lenRead.first
                    if (len < 0 || len > Int.MAX_VALUE || i + len.toInt() > message.size) return null
                    val end = i + len.toInt()
                    val value = message.copyOfRange(i, end)
                    if (fieldNo == wantedField) return value
                    i = end
                }
                5 -> {
                    if (i + 4 > message.size) return null
                    i += 4
                }
                else -> return null
            }
        }
        return null
    }

    private fun stringFieldValue(message: ByteArray, wantedField: Int): String? {
        val bytes = nestedField(message, wantedField) ?: return null
        return runCatching { String(bytes, Charsets.UTF_8) }.getOrNull()
    }

    private fun readVarint(b: ByteArray, start: Int): Pair<Long, Int>? {
        var result = 0L
        var shift = 0
        var i = start
        while (i < b.size && shift < 64) {
            val x = b[i].toInt() and 0xFF
            result = result or ((x and 0x7F).toLong() shl shift)
            i++
            if (x and 0x80 == 0) return result to i
            shift += 7
        }
        return null
    }
}
