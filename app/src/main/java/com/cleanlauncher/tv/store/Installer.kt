package com.cleanlauncher.tv.store

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log

/**
 * Installs and uninstalls through Android's own installer. Every action shows the system's confirmation
 * popup: the launcher is a regular app, and the apps on this TV are update-owned by the Play Store.
 */
object Installer {
    private const val TAG = "StoreInstaller"
    const val ACTION_STATUS = "com.cleanlauncher.tv.store.INSTALL_STATUS"
    const val EXTRA_PACKAGE = "com.cleanlauncher.tv.store.PACKAGE"
    const val EXTRA_UNINSTALL = "com.cleanlauncher.tv.store.UNINSTALL"

    /** Final outcome of an install or uninstall, reported once the system is done (or the user declined). */
    fun interface Listener { fun onResult(packageName: String, uninstall: Boolean, success: Boolean, message: String?) }

    @Volatile var listener: Listener? = null

    /** Whether the user has allowed the launcher to install apps ("Install unknown apps"). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** The settings screen where the user allows that. */
    fun allowInstallsIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Opens an install session for [packageName] that files are streamed into while they download (several at
     * once is fine). [size] is the apps' total size. Finish with [commit], or [abandon] to drop it.
     */
    fun begin(context: Context, packageName: String, size: Long): PackageInstaller.Session {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(packageName)
            if (size > 0) setSize(size)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) setInstallReason(android.content.pm.PackageManager.INSTALL_REASON_USER)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        sessions[packageName] = id
        return try {
            installer.openSession(id)
        } catch (e: Exception) {
            abandon(context, packageName)
            throw e
        }
    }

    /** Hands the session's files to Android, which then asks the user to confirm. */
    fun commit(context: Context, packageName: String, session: PackageInstaller.Session) {
        val id = sessions[packageName] ?: error("No install session for $packageName")
        session.commit(statusSender(context, packageName, uninstall = false, requestCode = id))
    }

    /** Asks the system to uninstall [packageName] (it shows its own confirmation). */
    fun uninstall(context: Context, packageName: String) {
        context.packageManager.packageInstaller.uninstall(
            packageName,
            statusSender(context, packageName, uninstall = true, requestCode = packageName.hashCode()),
        )
    }

    /** Whether the launcher is on screen (set by MainActivity); confirmations wait for it otherwise. */
    @Volatile var appVisible = false

    private val waiting = LinkedHashMap<String, Intent>()

    /**
     * Shows the system's confirmation now if the launcher is on screen. Otherwise it waits until you're back home:
     * Android blocks popups from apps in the background, and it shouldn't interrupt what you're watching anyway.
     */
    /** Install sessions waiting for the user, and their last confirmation screens (to bring one back). */
    private val sessions = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val prompts = java.util.concurrent.ConcurrentHashMap<String, Intent>()

    /**
     * Shows [pkg]'s install confirmation again: it can end up behind another app (Home pressed while it was up)
     * without the install being declined. False if there's none.
     */
    fun showPrompt(context: Context, pkg: String): Boolean {
        val intent = prompts[pkg] ?: return false
        start(context, pkg, intent)
        return true
    }

    /** Gives up on [pkg]'s install that's waiting for confirmation. */
    fun abandon(context: Context, pkg: String) {
        prompts.remove(pkg)
        synchronized(waiting) { waiting.remove(pkg) }
        sessions.remove(pkg)?.let { runCatching { context.packageManager.packageInstaller.abandonSession(it) } }
    }

    private fun confirm(context: Context, pkg: String, intent: Intent) {
        prompts[pkg] = intent
        if (appVisible) start(context, pkg, intent) else synchronized(waiting) { waiting[pkg] = intent }
    }

    /** Shows confirmations that came in while the launcher was in the background (call when it's back on screen). */
    fun showWaiting(context: Context) {
        val pending = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
        pending.forEach { (pkg, intent) -> start(context, pkg, intent) }
    }

    private fun start(context: Context, pkg: String, intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { Log.w(TAG, "can't show the confirmation for $pkg", it) }
    }

    private fun statusSender(context: Context, packageName: String, uninstall: Boolean, requestCode: Int) =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            // Explicit: the receiver has no intent filter (nothing else may send it statuses).
            Intent(ACTION_STATUS).setClass(context, StatusReceiver::class.java)
                .putExtra(EXTRA_PACKAGE, packageName)
                .putExtra(EXTRA_UNINSTALL, uninstall),
            // Mutable: the system fills in the status extras.
            PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0),
        ).intentSender

    /** Receives the installer's status: shows the system popup when it asks for one, reports the outcome. */
    class StatusReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val pkg = intent.getStringExtra(EXTRA_PACKAGE) ?: return
            val uninstall = intent.getBooleanExtra(EXTRA_UNINSTALL, false)
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    confirm(context, pkg, confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                else -> {
                    val ok = status == PackageInstaller.STATUS_SUCCESS
                    val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    Log.i(TAG, "${if (uninstall) "uninstall" else "install"} $pkg -> status $status $message")
                    if (!uninstall) { sessions.remove(pkg); prompts.remove(pkg) }
                    listener?.onResult(pkg, uninstall, ok, if (ok) null else message)
                }
            }
        }
    }
}
