package id.studio3d.app.work

import id.studio3d.app.StudioApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.atomic.AtomicBoolean

/** Membaca Google Sheet terus-menerus selama proses aplikasi hidup. Saat aplikasinya ditutup, detak 15 menit yang membacanya. */
object SheetWatch {
    private val running = AtomicBoolean()

    fun start(app: StudioApp) {
        if (!running.compareAndSet(false, true)) return
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            while (true) {
                delay(20_000)
                val s = app.core.state.value
                // Kantor yang mati tidak membaca apa pun.
                if (s.company.sheet.isEmpty() || s.channels.none { it.settings.enabled }) continue
                val fresh = runCatching { app.core.call("readSheet").jsonPrimitive.content == "true" }.getOrDefault(false)
                if (fresh) CompanyWorker.runNow(app)
            }
        }
    }
}
