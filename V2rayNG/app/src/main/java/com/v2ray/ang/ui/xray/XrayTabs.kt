package com.v2ray.ang.ui.xray

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * In-page tabs of the Xray screen. [navIndex] is the slot in the glass nav bar
 * (0 Xray, 1 AmneziaWG, 2 Menu, 3 Settings). All four are in-page tabs, so every switch
 * uses the same AnimatedContent transition.
 */
internal enum class XrayTab(val navIndex: Int) {
    Xray(0),
    Awg(1),
    Menu(2),
    Settings(3),
}

/**
 * Tab selection with the same rules as a NavController bottom-bar setup:
 *  - launchSingleTop: re-selecting the current tab does nothing;
 *  - popUpTo(start): the back stack never grows past [start] + the current tab,
 *    so Back from any tab returns to [start], and Back on [start] leaves the screen;
 *  - the selection itself survives recreation (see [Saver]).
 *
 * Each tab's own UI state (scroll position etc.) is saved/restored separately with a
 * SaveableStateHolder in XrayScreen, which is the saveState/restoreState half.
 */
@Stable
internal class XrayTabState(initial: XrayTab = XrayTab.Xray) {
    val start: XrayTab = XrayTab.Xray

    var current: XrayTab by mutableStateOf(initial)
        private set

    val canGoBack: Boolean get() = current != start

    fun select(tab: XrayTab) {
        if (tab == current) return
        current = tab
    }

    /** Pops to [start]. Returns false when already there (let the system handle Back). */
    fun back(): Boolean {
        if (!canGoBack) return false
        current = start
        return true
    }

    companion object {
        val Saver: Saver<XrayTabState, Int> = Saver(
            save = { it.current.ordinal },
            restore = { XrayTabState(XrayTab.entries.getOrElse(it) { XrayTab.Xray }) },
        )
    }
}

@Composable
internal fun rememberXrayTabState(initial: XrayTab = XrayTab.Xray): XrayTabState =
    rememberSaveable(saver = XrayTabState.Saver) { XrayTabState(initial) }
