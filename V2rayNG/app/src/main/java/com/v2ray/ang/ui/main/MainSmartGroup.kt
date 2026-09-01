package com.v2ray.ang.ui.main

import android.content.Context
import android.widget.Toast
import com.v2ray.ang.handler.AngConfigManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Remarks used for the auto-generated policy group. */
const val SMART_GROUP_REMARKS = "SMART"

/**
 * UI compatibility wrapper for the old long-press shortcut. Automatic creation
 * now lives in AngConfigManager so every successful subscription import/update
 * (including background service updates) follows the same idempotent path.
 *
 * Always dispatches off the calling thread: when Auto Mode's Auto Engine
 * toggle is on, [AngConfigManager.refreshSmartPolicyGroup] does real (if
 * brief and isolated) network probing to rank candidates, and this function
 * is called directly from Compose long-press handlers running on the UI
 * thread — that probing must never block it. [onComplete] runs back on the
 * main thread once the group has actually been created/updated, so callers
 * that need to refresh UI state afterward (e.g. re-reading the group list)
 * do so at the right time instead of racing the background work.
 */
fun createOrUpdateSmartPolicyGroup(
    context: Context,
    subscriptionId: String,
    subRemarks: String,
    onComplete: () -> Unit = {},
) {
    if (subscriptionId.isEmpty()) {
        Toast.makeText(
            context,
            "Long press a subscription tab to build a SMART group",
            Toast.LENGTH_SHORT
        ).show()
        return
    }

    CoroutineScope(Dispatchers.IO).launch {
        val created = AngConfigManager.refreshSmartPolicyGroup(
            subscriptionId = subscriptionId,
            subRemarks = subRemarks
        )
        withContext(Dispatchers.Main) {
            Toast.makeText(
                context,
                if (created) "SMART group created and pinned for $subRemarks"
                else "SMART group updated and pinned for $subRemarks",
                Toast.LENGTH_SHORT
            ).show()
            onComplete()
        }
    }
}
