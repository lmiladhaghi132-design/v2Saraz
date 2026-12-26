package com.styropyr0.prismal.internal

import android.util.Log
import android.view.View
import androidx.annotation.Keep
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsNode
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy


@Keep
internal object PrismalPlatformMagnifierBridge {
    private const val TAG = "PrismalMagnifier"
    private const val POSITION_KEY_NAME = "MagnifierPositionInRoot"

    private var loggedFailure = false

    fun find(view: View, boundsInRoot: Rect, silenceSystemMagnifier: Boolean): PrismalMagnifierSource? {
        return try {
            val root = (view as? RootForTest)?.semanticsOwner?.unmergedRootSemanticsNode ?: return null
            val lambda = findPositionLambda(root, boundsInRoot) ?: return null
            val keepSilenced = if (silenceSystemMagnifier) silencer(lambda) else null
            @Suppress("UNCHECKED_CAST")
            val position = lambda as () -> Offset
            // Re-checked on every read (once per frame): Compose writes the real factory back into the
            // node whenever the magnifier modifier updates, which would bring the system magnifier back.
            PrismalMagnifierSource {
                try {
                    keepSilenced?.invoke()
                } catch (t: Throwable) {
                    logOnce("Could not keep the system magnifier hidden", t)
                }
                position()
            }
        } catch (t: Throwable) {
            logOnce("Could not locate the text field magnifier", t)
            null
        }
    }

    private fun findPositionLambda(node: SemanticsNode, boundsInRoot: Rect): Any? {
        for ((key, value) in node.config) {
            if (key.name == POSITION_KEY_NAME && value is Function0<*> &&
                node.boundsInRoot.overlaps(boundsInRoot)
            ) {
                return value
            }
        }
        for (child in node.children) {
            findPositionLambda(child, boundsInRoot)?.let { return it }
        }
        return null
    }

    /** Returns an action that hides the system magnifier again whenever Compose has restored it. */
    private fun silencer(positionLambda: Any): (() -> Unit)? {
        val magnifierNode = capturedMagnifierNode(positionLambda) ?: run {
            logOnce("Magnifier node not found; system magnifier stays", null)
            return null
        }
        val factoryField = magnifierNode.javaClass.findField("platformMagnifierFactory") ?: run {
            logOnce("platformMagnifierFactory not found; system magnifier stays", null)
            return null
        }
        val magnifierField = magnifierNode.javaClass.findField("magnifier")
        val noOp = noOpFactory(factoryField.type)

        val silence: () -> Unit = {
            val current = factoryField.get(magnifierNode)
            // Another host may already have installed its own no-op factory; leave that one alone.
            if (current != null && !Proxy.isProxyClass(current.javaClass)) {
                factoryField.set(magnifierNode, noOp)
                magnifierField?.get(magnifierNode)?.let { existing ->
                    existing.javaClass.methods
                        .firstOrNull { it.name == "dismiss" && it.parameterCount == 0 }
                        ?.apply { isAccessible = true }
                        ?.invoke(existing)
                }
                magnifierField?.set(magnifierNode, null)
            }
        }
        silence()
        return silence
    }

    private fun capturedMagnifierNode(lambda: Any): Any? {
        var cls: Class<*>? = lambda.javaClass
        while (cls != null && cls != Any::class.java) {
            for (field in cls.declaredFields) {
                if (field.type.isPrimitive) continue
                field.isAccessible = true
                val captured = field.get(lambda) ?: continue
                if (captured.javaClass.findField("platformMagnifierFactory") != null) return captured
            }
            cls = cls.superclass
        }
        return null
    }

    private fun noOpFactory(factoryType: Class<*>): Any {
        val magnifierType = factoryType.methods
            .firstOrNull { it.name.startsWith("create") }
            ?.returnType
            ?: error("PlatformMagnifierFactory.create not found")
        val noOpMagnifier = noOpProxy(magnifierType, null)
        return noOpProxy(factoryType, magnifierType to noOpMagnifier)
    }

    private fun noOpProxy(type: Class<*>, returns: Pair<Class<*>, Any>?): Any {
        val handler = InvocationHandler { proxy, method, args ->
            when {
                method.declaringClass == Any::class.java -> when (method.name) {
                    "equals" -> proxy === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    else -> "PrismalNoOp${type.simpleName}"
                }
                returns != null && method.returnType == returns.first -> returns.second
                method.returnType == java.lang.Boolean.TYPE -> true
                method.returnType == java.lang.Long.TYPE -> 0L
                method.returnType == java.lang.Integer.TYPE -> 0
                method.returnType == java.lang.Float.TYPE -> 0f
                else -> null
            }
        }
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler)
    }

    private fun Class<*>.findField(name: String): Field? {
        var cls: Class<*>? = this
        while (cls != null && cls != Any::class.java) {
            cls.declaredFields.firstOrNull { it.name == name }?.let {
                it.isAccessible = true
                return it
            }
            cls = cls.superclass
        }
        return null
    }

    private fun logOnce(message: String, t: Throwable?) {
        if (loggedFailure) return
        loggedFailure = true
        Log.w(TAG, message, t)
    }
}