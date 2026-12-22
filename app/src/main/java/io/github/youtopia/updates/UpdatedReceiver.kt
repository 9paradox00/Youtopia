package io.github.youtopia.updates

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.youtopia.BuildConfig
import io.github.youtopia.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Android closes an app that updates itself, and only opens it again if it was in front: otherwise this offers to. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        // Otherwise it was put there by hand, or by a computer.
        val source = context.packageManager.getInstallSourceInfo(context.packageName)
        if (source.installingPackageName != context.packageName) return
        val result = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            delay(OPENING_MS)
            val isOpen = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (!isOpen) context.showUpdateNotice(
                context.getString(R.string.updated_to, BuildConfig.VERSION_NAME), context.getString(R.string.tap_to_open),
            )
            result.finish()
        }
    }

    private companion object {
        /** What Android takes to open the app. */
        const val OPENING_MS = 4_000L
    }
}
