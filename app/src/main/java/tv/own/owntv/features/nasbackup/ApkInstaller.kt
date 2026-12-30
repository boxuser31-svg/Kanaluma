package tv.own.owntv.features.nasbackup

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Hands a package of this app to Android. Core has the same for its own updates, closed to the app and always with a question. */
internal class ApkInstaller(private val context: Context) {
    enum class Result { DONE, NEEDS_USER, CANCELLED, NO_SPACE, REFUSED }

    /** An app may update itself without a question from Android 12, once the user lets it install apps. */
    val canBeSilent: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && context.packageManager.canRequestPackageInstalls()

    /** With [ask] Android's own question may open; without it that is [Result.NEEDS_USER] and nothing is shown. */
    suspend fun install(apk: File, ask: Boolean): Result = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        val id = installer.createSession(params)
        val result = CompletableDeferred<Result>()
        val action = "$ACTION.$id"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                    PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                        val question = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        if (!ask || question == null || runCatching { context.startActivity(question) }.isFailure) result.complete(Result.NEEDS_USER)
                    }
                    PackageInstaller.STATUS_SUCCESS -> result.complete(Result.DONE)
                    PackageInstaller.STATUS_FAILURE_ABORTED -> result.complete(Result.CANCELLED)
                    PackageInstaller.STATUS_FAILURE_STORAGE -> result.complete(Result.NO_SPACE)
                    else -> {
                        Log.w(TAG, "install refused status=$status message=${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                        result.complete(Result.REFUSED)
                    }
                }
            }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(action), ContextCompat.RECEIVER_NOT_EXPORTED)
        var answer: Result? = null
        try {
            installer.openSession(id).use { session ->
                session.openWrite("kanaluma-update", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out, 256 * 1024) }
                    session.fsync(out)
                }
                val intent = Intent(action).setPackage(context.packageName)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
            }
            // A question left open is not waited for forever: it counts as not answered.
            answer = withTimeoutOrNull(WAIT_MS) { result.await() }
            answer ?: Result.CANCELLED
        } finally {
            runCatching { context.unregisterReceiver(receiver) }
            // What was not installed must not keep its copy of the package.
            if (answer != Result.DONE) runCatching { installer.abandonSession(id) }
        }
    }

    private companion object {
        const val TAG = "ApkInstaller"
        const val ACTION = "tv.own.owntv.NAS_UPDATE_STATUS"
        const val WAIT_MS = 5 * 60_000L
    }
}
