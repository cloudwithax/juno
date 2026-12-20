package org.minerva.juno

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import org.minerva.juno.data.Downloads
import org.minerva.juno.data.Store

const val CHANNEL = "downloads"

class JunoApp : Application() {

    lateinit var store: Store
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        store = Store(this)
        Downloads.attach(store)

        // Nothing can be in flight in a fresh process, so anything marked active was interrupted.
        Downloads.current().filter { it.state.isActive }.forEach { task ->
            Downloads.update(task.id) {
                it.copy(state = org.minerva.juno.data.TaskState.PAUSED, rate = 0, note = "Interrupted")
            }
        }

        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Archive transfers in progress"
                setShowBadge(false)
            }
        )

        // Find an emulation card in the background so routing is ready before the
        // first download. A scan is a handful of stat() calls, but keep it off main.
        Thread {
            runCatching {
                val card = org.minerva.juno.data.EmuCard.detect(this)
                if (card != null) store.saveCard(card) else store.clearCard()
            }
        }.apply { isDaemon = true }.start()
    }

    companion object {
        lateinit var instance: JunoApp
            private set
    }
}

val Context.app: JunoApp get() = applicationContext as JunoApp
