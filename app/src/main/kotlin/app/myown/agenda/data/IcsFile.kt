package app.myown.agenda.data

import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalFactory
import app.myown.core.ical.ICalParser
import app.myown.core.ical.dtStart
import app.myown.core.ical.master
import app.myown.core.ical.summary
import java.util.UUID

/** Un événement lu dans un fichier .ics, avec ses exceptions s'il se répète. */
data class ImportedEvent(val uid: String, val title: String, val ics: String)

/** Lire un fichier .ics reçu, et en préparer un à envoyer. Rien d'Android ici. */
internal object IcsFile {

    /** Au-delà, ce n'est pas une invitation ni un agenda raisonnable : on refuse avant de le lire. */
    const val MAX_BYTES = 5_000_000

    /** Les événements du fichier, un par UID. Vide si le fichier n'en contient pas ; exception s'il est illisible. */
    fun read(text: String): List<ImportedEvent> {
        val body = text.removePrefix("\uFEFF").trimStart()
        require(body.startsWith("BEGIN:VCALENDAR", ignoreCase = true)) { "pas un fichier iCalendar" }
        // Certains exports mettent plusieurs VCALENDAR à la suite dans le même fichier.
        val calendars = body.split(Regex("(?im)(?=^BEGIN:VCALENDAR)")).filter { it.isNotBlank() }.map(ICalParser::parse)
        return calendars.flatMap { cal ->
            val zones = cal.children("VTIMEZONE")
            cal.children("VEVENT").filter { it.dtStart != null }
                // Sans UID, on en tire un du contenu : importer deux fois le même fichier ne crée pas de doublon.
                .onEach { e -> if (e.value("UID").isNullOrBlank()) e.set("UID", UUID.nameUUIDFromBytes(e.serialize().toByteArray()).toString()) }
                .groupBy { it.value("UID")!! }
                .map { (uid, events) ->
                    val used = events.flatMap { e -> e.properties.mapNotNull { it.param("TZID")?.trim('"') } }.toSet()
                    val out = ICalFactory.newCalendar(events.first())
                    out.components.clear()
                    zones.filter { it.value("TZID") in used }.forEach { out.components += it.deepCopy() }
                    out.components += events
                    ImportedEvent(uid, out.master("VEVENT")?.summary.orEmpty(), out.serialize())
                }
        }.distinctBy { it.uid }
    }

    /**
     * L'événement à partager, avec sa série s'il se répète. On n'écrit que ce qui le décrit : ni
     * participants, ni pièces jointes, ni champs propres au serveur, qui diraient où est le compte.
     */
    fun share(ics: String): String {
        val cal = ICalParser.parse(ics)
        val events = cal.children("VEVENT").map { e ->
            ICalComponent("VEVENT").also { c -> e.properties.filter { it.name.uppercase() in SHARED }.forEach { c.properties += it.copy() } }
        }
        val out = ICalFactory.newCalendar(events.first())
        out.components.clear()
        cal.children("VTIMEZONE").forEach { out.components += it.deepCopy() }
        out.components += events
        return out.serialize()
    }

    /** Nom de fichier lisible et accepté partout. */
    fun fileName(title: String): String =
        title.replace(Regex("[^\\p{L}\\p{N} _-]"), " ").replace(Regex("\\s+"), " ").trim().take(60).ifEmpty { "event" } + ".ics"

    private val SHARED = setOf(
        "UID", "DTSTAMP", "DTSTART", "DTEND", "DURATION", "RRULE", "RDATE", "EXDATE", "RECURRENCE-ID", "SEQUENCE",
        "SUMMARY", "LOCATION", "DESCRIPTION", "STATUS", "TRANSP", "GEO", "CATEGORIES",
    )
}
