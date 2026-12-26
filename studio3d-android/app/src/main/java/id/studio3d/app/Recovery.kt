package id.studio3d.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Process
import id.studio3d.app.core.args
import id.studio3d.app.media.Exits
import id.studio3d.app.work.CompanyWorker
import kotlin.system.exitProcess

/** Membuka lagi aplikasi yang berhenti karena kesalahan, dan melanjutkan pekerjaan tim yang terpotong. */
object Recovery {
    private const val SOON = 60_000L
    @Volatile private var visible = false

    fun arm(app: StudioApp) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(a: Activity) { visible = true }
            override fun onActivityStopped(a: Activity) { visible = false }
            override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
            override fun onActivityResumed(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
            override fun onActivityDestroyed(a: Activity) = Unit
        })
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            val memo = memo(app); val now = System.currentTimeMillis()
            val again = now - memo.getLong("jatuh", 0) < SOON
            memo.edit().putLong("jatuh", now).putString("sebab", "${e.javaClass.simpleName}: ${e.message.orEmpty().take(160)}").commit()
            // Yang jatuh lagi dalam semenit tidak dibuka terus-menerus; pekerjaannya tetap dilanjutkan WorkManager.
            if (visible && !again) {
                runCatching { app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)) }
                Process.killProcess(Process.myPid()); exitProcess(10)
            }
            before?.uncaughtException(t, e)
        }
    }

    /** Bila sebelumnya mati mendadak: sebabnya dicatat di aktivitas, lalu tim langsung bekerja lagi tanpa menunggu detak 15 menit. */
    fun resume(app: StudioApp) {
        val memo = memo(app); val now = System.currentTimeMillis()
        val why = memo.getString("sebab", null) ?: Exits.why(app, memo.getLong("nyala", now)) { it == app.packageName }
        memo.edit().putLong("nyala", now).remove("sebab").apply()
        if (why == null) return
        app.core.send("fell", args("why" to why))
        CompanyWorker.runNow(app)
    }

    private fun memo(c: Context) = c.getSharedPreferences("pemulihan", Context.MODE_PRIVATE)
}
