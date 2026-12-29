package app.myown.agenda

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** L'autre appli (Agenda ou Tâches) vient d'envoyer des tâches à Nextcloud : on se resynchronise. */
class SyncNudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as AgendaApp
        if (app.store.current.value != null) app.repository.requestSyncAfterTasksApp()
    }
}
