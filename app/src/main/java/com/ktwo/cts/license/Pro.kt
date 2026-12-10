package com.ktwo.cts.license

import android.content.Context
import com.ktwo.cts.data.Prefs
import com.ktwo.cts.root.RootShell
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Activations open smart features; the ordinary App remains usable before activation. */
object Pro {
    suspend fun sync(context: Context) = withContext(Dispatchers.IO) {
        if (KinActivity.hasActivation(context)) {
            Prefs.setProUnlocked(context, true)
            syncActivityEntitlement()
        } else if (Shell.getCachedShell()?.isRoot == true) {
            // Preserve existing legacy licences only when Root is already available.
            // Viewing activities must never trigger a new Root prompt.
            License.pushEntitlementToDaemon()
            if (License.state() == License.State.VALID) Prefs.setProUnlocked(context, true)
        }
    }

    // Never initiate a Root prompt for simple one-tap activation. On a rooted
    // installation with no cached shell the normal boot/config paths retry later.
    internal fun syncActivityEntitlement() {
        runCatching {
            if (Shell.getCachedShell()?.isRoot == true)
                RootShell.writeDaemonAuth(true, "Kin 免费激活", "")
        }
    }

    /** Called by the already Root-enabled boot path. No network. */
    fun syncDaemonAtBoot(context: Context) {
        if (KinActivity.hasActivation(context)) syncActivityEntitlement()
        else License.pushEntitlementToDaemon()
    }
}
