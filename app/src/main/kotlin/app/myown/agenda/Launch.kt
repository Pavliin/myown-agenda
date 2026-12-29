package app.myown.agenda

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import app.myown.agenda.ui.MainActivity

/** Ce que l'appli doit montrer à l'ouverture : depuis un rappel, un raccourci, le widget ou un fichier. */
sealed class Launch {
    /** Une occurrence précise, par sa clé (voir Occurrence.key). */
    data class Open(val key: String) : Launch()
    data object NewEvent : Launch()
    data object Today : Launch()
    data class Import(val uri: Uri) : Launch()

    companion object {
        const val NEW_EVENT = "app.myown.agenda.action.NEW_EVENT"
        const val TODAY = "app.myown.agenda.action.TODAY"
        private const val KEY = "occurrence"

        fun intent(context: Context, action: String? = null): Intent = Intent(context, MainActivity::class.java).setAction(action)

        /** [key] null : ouvre simplement l'appli. L'adresse rend l'intention unique, une par ligne du widget. */
        fun open(context: Context, key: String?): Intent = intent(context).apply {
            if (key != null) putExtra(KEY, key).setData(Uri.fromParts("myown-agenda", key, null))
        }

        fun of(intent: Intent): Launch? = when (intent.action) {
            NEW_EVENT -> NewEvent
            TODAY -> Today
            Intent.ACTION_VIEW -> intent.data?.let(::Import)
            Intent.ACTION_SEND -> stream(intent)?.let(::Import)
            else -> intent.getStringExtra(KEY)?.let(::Open)
        }

        @Suppress("DEPRECATION")
        private fun stream(intent: Intent): Uri? =
            if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM)
    }
}
