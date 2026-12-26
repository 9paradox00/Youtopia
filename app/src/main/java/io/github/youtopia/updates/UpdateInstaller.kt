package io.github.youtopia.updates

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.PendingIntentCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.withStarted
import io.github.youtopia.AppLanguage
import io.github.youtopia.BuildConfig
import io.github.youtopia.R
import io.github.youtopia.data.safeDescription
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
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
 * The first time it asks the user whether the app may install anything, and later on goes without questions. Android 11
 * and older ask every time.
 */
class UpdateInstaller(private val context: Context) {
    private val installer = context.packageManager.packageInstaller

    /**
     * Only returns if it fails or the system is slow to close the app.
     *
     * With the APK goes its profile, if there's one: Android then compiles what the app runs most while installing it,
     * instead of some day later when the phone is idle and charging, and the new version is as fast from its first
     * start. Should anything go wrong with the profile, the APK is installed alone.
     *
     * If there's a patch for the installed version, it's downloaded instead of the APK, twenty times less. Should it
     * not fit, the APK is downloaded whole.
     */
    suspend fun install(source: ReleaseSource, update: AppUpdate, onStep: (UpdateState) -> Unit) {
        // It's made for the newest ones, see profile.py. Older ones find theirs in the APK.
        var profile = if (update.profileSizeBytes > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            withContext(Dispatchers.IO) {
                runCatching { source.profile(update) }.onFailure { Log.w(TAG, "No profile: ${it.safeDescription}") }.getOrNull()
            }
        } else {
            null
        }
        var patch = update.patchFrom(BuildConfig.VERSION_CODE)
        while (true) {
            try {
                return install(source, update, patch, profile, onStep)
            } catch (e: BadPatchException) {
                Log.w(TAG, "Bad patch: ${e.message}")
                patch = null
            } catch (e: ProfileRefusedException) {
                Log.w(TAG, "Profile refused: ${e.message}")
                profile = null
            }
        }
    }

    private suspend fun install(
        source: ReleaseSource,
        update: AppUpdate,
        patch: AppUpdate.Patch?,
        profile: ByteArray?,
        onStep: (UpdateState) -> Unit,
    ) =
        withContext(Dispatchers.IO) {
            // Left from the last time, if the app was closed amid it.
            installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }

            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(update.sizeBytes)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setInstallReason(PackageManager.INSTALL_REASON_USER)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
            }
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { session ->
                    val job = coroutineContext
                    val onProgress = { progress: Float ->
                        job.ensureActive()
                        onStep(UpdateState.Downloading(update, progress))
                    }
                    session.openWrite("Youtopia.apk", 0, update.sizeBytes).use { output ->
                        if (patch != null) {
                            source.download(update, patch) {
                                applyPatch(installedApk(), it.telling(patch.sizeBytes, onProgress), update.sizeBytes, output)
                            }
                        } else {
                            source.download(update) {
                                val written = it.telling(update.sizeBytes, onProgress).copyTo(output, BUFFER)
                                if (written != update.sizeBytes) throw IOException("$written bytes instead of ${update.sizeBytes}")
                            }
                        }
                        session.fsync(output)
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

    /** Android keeps the APK just as it was installed. */
    private fun installedApk(): ByteBuffer =
        FileInputStream(context.applicationInfo.sourceDir).use { it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.channel.size()) }

    /** Tells how much of it has been read. */
    private fun InputStream.telling(size: Long, onProgress: (Float) -> Unit) = object : FilterInputStream(this) {
        private var done = 0L

        override fun read(): Int = super.read().also { if (it >= 0) tell(1) }
        override fun read(bytes: ByteArray, offset: Int, length: Int): Int =
            super.read(bytes, offset, length).also { if (it > 0) tell(it) }

        private fun tell(count: Int) {
            done += count
            onProgress(done.toFloat() / size)
        }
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
            val intent = Intent(ACTION).setPackage(context.packageName)
            val answer = PendingIntentCompat.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT, /* isMutable= */ true)
            commit(checkNotNull(answer).intentSender)
            for (answer in answers) {
                when (val status = answer.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val question = IntentCompat.getParcelableExtra(answer, Intent.EXTRA_INTENT, Intent::class.java)
                        onAsked()
                        // Android doesn't let an app that's out of sight open anything.
                        val lifecycle = ProcessLifecycleOwner.get().lifecycle
                        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) context.showUpdateNotice(
                            AppLanguage.of(context).getString(R.string.update_ready), AppLanguage.of(context).getString(R.string.tap_to_install),
                        )
                        lifecycle.withStarted {
                            context.startActivity(checkNotNull(question).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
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
