package com.v2ray.ang.ui.xray

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.v2ray.ang.ui.glass.rememberReducedMotion
import kotlin.math.abs
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Happ/iOS-style spring overscroll for a vertical LazyColumn/LazyVerticalGrid.
 *
 * Apply to the list and pass `overscrollEffect = null` to the list itself, so the platform
 * stretch/glow does not consume the delta first. The fixed hero above the list is outside
 * this modifier and never moves; [clipToBounds] keeps the pulled list from drawing over
 * the hero or the bottom nav. Pure translation (no content stretch, unlike Android's
 * platform effect). Vertical only, so RTL is unaffected. With Reduce Motion on, this is
 * a no-op and the list simply stops at its edges.
 *
 * Edge-only by construction, so it can never stick or eat scroll mid-list:
 * - Only a direct finger drag ([NestedScrollSource.UserInput]) past a real edge
 *   ([canScrollBackward]/[canScrollForward] both consulted) creates a pull. Leftover
 *   delta from a fling or a programmatic scroll ([NestedScrollSource.SideEffect]) is
 *   never accumulated: a fling that hits an edge gets one spring bump from
 *   [NestedScrollConnection.onPostFling] instead, and a programmatic scroll is untouched.
 *   (Accumulating fling leftover was the old bug: the offset stayed displaced with no
 *   finger down and nothing to spring it back, so the next scroll first had to unwind
 *   it and felt stuck.)
 * - Unwinding consumes delta only while the list is still at that edge. If the list has
 *   already moved away, the displacement is stale: no delta is eaten and it springs
 *   home alongside the scroll.
 * - Every path that can leave an offset springs it home: release (pointer-up backup and
 *   onPreFling), fling end (onPostFling, including a fling that decayed before fully
 *   unwinding), and grabbing the list mid-spring hands the offset to the finger.
 *
 * Resistance is the iOS rubber band: display = maxPull * (1 - 1 / (1 + 0.55 * raw /
 * maxPull)), so the pull starts at 0.55x finger travel and stiffens smoothly with no
 * hard cap to hit. Returning is 1:1 with the finger. The spring home is soft
 * (damping 0.82, stiffness 320): a hint of overshoot, no wobble.
 */
@Composable
internal fun Modifier.springOverscroll(
    enabled: Boolean = true,
    canScrollBackward: () -> Boolean = { true },
    canScrollForward: () -> Boolean = { true },
): Modifier {
    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val maxPullPx = with(LocalDensity.current) { 120.dp.toPx() }
    var offsetPx by remember { mutableFloatStateOf(0f) }
    // Raw finger travel past the edge; offsetPx is its rubber-banded display value.
    // A plain holder, not state: only the scroll callbacks read it.
    val rawPullPx = remember { floatArrayOf(0f) }
    var springJob by remember { mutableStateOf<Job?>(null) }
    val canBack by rememberUpdatedState(canScrollBackward)
    val canForward by rememberUpdatedState(canScrollForward)

    fun rubberBand(raw: Float): Float =
        sign(raw) * maxPullPx * (1f - 1f / (1f + 0.55f * abs(raw) / maxPullPx))

    fun syncRawFromOffset() {
        val display = abs(offsetPx).coerceAtMost(maxPullPx * 0.98f)
        rawPullPx[0] = if (display == 0f) 0f
        else sign(offsetPx) * (maxPullPx / 0.55f) * (display / (maxPullPx - display))
    }

    fun springBack(initialVelocity: Float = 0f) {
        if (offsetPx == 0f && initialVelocity == 0f) return
        springJob?.cancel()
        // Cap the entry velocity so even a hard fling overshoots by less than ~half maxPull.
        val velocity = initialVelocity.coerceIn(-maxPullPx * 11f, maxPullPx * 11f)
        springJob = scope.launch {
            val anim = Animatable(offsetPx)
            anim.animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 320f),
                initialVelocity = velocity,
            ) { offsetPx = value }
            offsetPx = 0f
            rawPullPx[0] = 0f
        }
    }

    val connection = remember(maxPullPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y == 0f) return Offset.Zero
                val current = offsetPx
                if (current == 0f) return Offset.Zero
                val atEdge = if (current > 0f) !canBack() else !canForward()
                if (!atEdge) {
                    // Stale displacement: the list is mid-scroll, so never eat its delta.
                    // Settle home alongside it (once; not restarted per delta).
                    if (springJob?.isActive != true) springBack()
                    return Offset.Zero
                }
                // Moving further into the edge: the list (then onPostScroll) handles it.
                if (available.y * current >= 0f) return Offset.Zero
                // Finger/fling moving back toward the content first unwinds the
                // overscroll 1:1, only the remainder scrolls the list.
                springJob?.cancel()
                val consumedY = if (abs(available.y) <= abs(current)) available.y else -current
                offsetPx = current + consumedY
                syncRawFromOffset()
                return Offset(0f, consumedY)
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                // Only a direct drag past an edge pulls. Fling/programmatic leftover
                // (SideEffect) must never accumulate here: nothing would spring it back.
                if (available.y == 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val pastTop = available.y > 0f && !canBack()
                val pastBottom = available.y < 0f && !canForward()
                if (!pastTop && !pastBottom) return Offset.Zero
                if (offsetPx != 0f && available.y * offsetPx < 0f) return Offset.Zero
                springJob?.cancel()
                rawPullPx[0] += available.y
                offsetPx = rubberBand(rawPullPx[0])
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offsetPx == 0f) return Velocity.Zero
                return if (available.y * offsetPx > 0f) {
                    // Released with velocity into the edge: consume the fling, its
                    // velocity (rubber-banded) feeds the spring home.
                    springBack(initialVelocity = available.y * 0.55f)
                    available
                } else {
                    // Fling back into the content: cancel the pointer-up spring and let
                    // the fling unwind the offset via onPreScroll; onPostFling springs
                    // home whatever is left if the fling decays first.
                    springJob?.cancel()
                    syncRawFromOffset()
                    Velocity.Zero
                }
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (offsetPx != 0f) {
                    // Guaranteed settle: no offset ever survives a fling.
                    springBack(
                        initialVelocity = if (available.y * offsetPx > 0f) available.y * 0.55f else 0f,
                    )
                    return available
                }
                // Fling hit an edge: one soft bump, as a spring home entered with the
                // fling's velocity. A fling that merely decayed mid-list reports ~no
                // remaining velocity and is not at an edge, so it never bumps.
                if (abs(available.y) < 140f) return Velocity.Zero
                val hitTop = available.y > 0f && !canBack()
                val hitBottom = available.y < 0f && !canForward()
                if (!hitTop && !hitBottom) return Velocity.Zero
                springBack(initialVelocity = available.y * 0.32f)
                return available
            }
        }
    }

    if (!enabled || reducedMotion) return this

    return this
        .clipToBounds()
        .graphicsLayer { translationY = offsetPx }
        .nestedScroll(connection)
        .pointerInput(Unit) {
            // Observe (never consume) so swipe/reorder/scroll keep working. Grabbing the
            // list mid-spring/bump hands the offset to the finger; releasing while
            // overscrolled springs back even if no fling follows (onPreFling then
            // cancels or restarts it with the fling velocity, as appropriate).
            awaitPointerEventScope {
                var wasPressed = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.any { it.pressed }
                    if (pressed) {
                        wasPressed = true
                        if (springJob?.isActive == true) {
                            springJob?.cancel()
                            syncRawFromOffset()
                        }
                    } else if (wasPressed) {
                        wasPressed = false
                        if (offsetPx != 0f) springBack()
                    }
                }
            }
        }
}
