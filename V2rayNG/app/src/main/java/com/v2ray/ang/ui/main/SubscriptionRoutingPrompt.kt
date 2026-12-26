package com.v2ray.ang.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.v2ray.ang.R
import com.v2ray.ang.extension.toastError
import com.v2ray.ang.extension.toastSuccess
import com.v2ray.ang.handler.SubscriptionRouting
import com.v2ray.ang.ui.compose.ChoiceDialog
import kotlinx.coroutines.launch

/**
 * Asks, for a routing that came with a subscription, whether to use the subscription's
 * routing or keep the app's current one. Shown on top of the main screens.
 *
 * Dismissing (tap outside / back) postpones the question; the offer stays pending.
 */
@Composable
fun SubscriptionRoutingPromptHost() {
    val context = LocalContext.current
    val version by SubscriptionRouting.version.collectAsState()
    // The update may have run in another process (background auto-update): re-read on resume.
    var resumeTick by remember { mutableIntStateOf(0) }
    // Postponed in this session only; asked again next time the app is opened.
    var postponed by remember { mutableStateOf(emptySet<String>()) }
    // Accepting may download geo files, so it runs in the background; ignore taps meanwhile.
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }

    val pending = remember(version, resumeTick, postponed) {
        SubscriptionRouting.pending().firstOrNull { it.subId !in postponed }
    } ?: return

    val hasGeo = pending.geoipUrl != null || pending.geositeUrl != null

    ChoiceDialog(
        title = stringResource(R.string.sub_routing_prompt_title),
        message = stringResource(
            if (hasGeo) R.string.sub_routing_prompt_message_geo else R.string.sub_routing_prompt_message,
            pending.subRemarks,
            pending.ruleCount
        ),
        primaryText = stringResource(R.string.sub_routing_use_subscription),
        secondaryText = stringResource(R.string.sub_routing_keep_app),
        onPrimary = {
            if (!busy) {
                busy = true
                scope.launch {
                    when (SubscriptionRouting.accept(pending.subId)) {
                        SubscriptionRouting.AcceptResult.OK -> context.toastSuccess(R.string.sub_routing_applied)
                        SubscriptionRouting.AcceptResult.GEO_FAILED -> context.toastError(R.string.sub_routing_geo_failed)
                        SubscriptionRouting.AcceptResult.FAILED -> context.toastError(R.string.toast_failure)
                    }
                    busy = false
                    resumeTick++
                }
            }
        },
        onSecondary = {
            if (!busy) {
                SubscriptionRouting.decline(pending.subId)
                resumeTick++
            }
        },
        onDismiss = { if (!busy) postponed = postponed + pending.subId },
        loading = busy,
        loadingText = stringResource(
            if (hasGeo) R.string.sub_routing_downloading else R.string.sub_routing_applying
        )
    )
}
