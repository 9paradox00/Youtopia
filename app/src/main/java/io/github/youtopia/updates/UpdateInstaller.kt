package io.github.youtopia.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import io.github.youtopia.data.safeDescription
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** The user has said no to the system's question. */
class InstallDeclinedException : Exception()

/**
 * Installs an APK over the app itself. Android checks that it's signed with the same key, and refuses any other.
 *
 * The first time it asks the user whether the app may install anything, and later on goes without questions.
 */
class UpdateInstaller(private val context: Context) {
    private val installer = context.packageManager.packageInstaller

    /**
     * Only returns if it fails or the system is slow to close the app.
     *
     * With the APK goes its profile, if there's one: Android then compiles what the app runs most while installing it,
     * instead of some day later when the phone is idle and charging, and the new version is as fast from its first
     * start. Should anything go wrong with the profile, the APK is installed alone.
     */
    suspend fun install(source: ReleaseSource, update: AppUpdate, onStep: (UpdateState) -> Unit) {
        val profile = if (update.profileSizeBytes > 0) {
            withContext(Dispatchers.IO) {
                runCatching { source.profile(update) }.onFailure { Log.w(TAG, "No profile: ${it.safeDescription}") }.getOrNull()
            }
        } else {
            null
        }
        try {
            install(source, update, profile, onStep)
        } catch (e: ProfileRefusedException) {
            Log.w(TAG, "Profile refused: ${e.message}")
            install(source, update, profile = null, onStep)
        }
    }

    private suspend fun install(source: ReleaseSource, update: AppUpdate, profile: ByteArray?, onStep: (UpdateState) -> Unit) =
        withContext(Dispatchers.IO) {
            // Left from the last time, if the app was closed amid it.
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }

            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(update.sizeBytes)
                setInstallReason(PackageManager.INSTALL_REASON_USER)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    val job = coroutineContext
                    source.download(update) { apk ->
                        session.write(apk, update.sizeBytes) {
                            job.ensureActive()
                            onStep(UpdateState.Downloading(update, it))
                        }
                    }
                    // Its name is the APK's, as Android pairs them.
                    if (profile != null) session.openWrite("Youtopia.dm", 0, profile.size.toLong()).use { output ->
                        output.write(profile)
                        session.fsync(output)
                    }
                    job.ensureActive()
                    onStep(UpdateState.Installing(update))
                    session.commitAndWait(id, hasProfile = profile != null) { onStep(UpdateState.Asking(update)) }
                }
            } catch (e: Throwable) {
                runCatching { installer.abandonSession(id) }
                throw e
            }
        }

    private fun PackageInstaller.Session.write(apk: InputStream, size: Long, onProgress: (Float) -> Unit) =
        openWrite("Youtopia.apk", 0, size).use { output ->
            val buffer = ByteArray(BUFFER)
            var written = 0L
            while (true) {
                val count = apk.read(buffer)
                if (count < 0) break
                output.write(buffer, 0, count)
                written += count
                onProgress(written.toFloat() / size)
            }
            if (written != size) throw IOException("$written bytes instead of $size")
            fsync(output)
        }

    private suspend fun PackageInstaller.Session.commitAndWait(id: Int, hasProfile: Boolean, onAsked: () -> Unit) {
        val answers = Channel<Intent>(Channel.UNLIMITED)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                answers.trySend(intent)
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        try {
            // The system writes its answer into the intent.
            val flags = PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            commit(PendingIntent.getBroadcast(context, id, Intent(ACTION).setPackage(context.packageName), flags).intentSender)
            for (answer in answers) {
                when (val status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val question = IntentCompat.getParcelableExtra(answer, Intent.EXTRA_INTENT, Intent::class.java)
                        onAsked()
                        context.startActivity(checkNotNull(question).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    PackageInstaller.STATUS_SUCCESS -> return
                    PackageInstaller.STATUS_FAILURE_ABORTED -> throw InstallDeclinedException()
                    else -> {
                        val message = "$status, ${answer.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}"
                        // Some phones may want more of a profile than Android itself does. Without it, it's as before.
                        if (hasProfile) throw ProfileRefusedException(message)
                        error("Not installed: $message")
                    }
                }
            }
        } finally {
            context.unregisterReceiver(receiver)
        }
    }

    private class ProfileRefusedException(message: String) : Exception(message)

    private companion object {
        const val TAG = "UpdateInstaller"
        const val ACTION = "io.github.youtopia.UPDATE_ANSWER"
        const val BUFFER = 128 * 1024
    }
}
