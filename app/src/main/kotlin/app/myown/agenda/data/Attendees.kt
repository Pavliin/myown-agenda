package app.myown.agenda.data

import app.myown.core.ical.ICalComponent
import app.myown.core.ical.ICalDate
import app.myown.core.ical.ICalParser
import app.myown.core.ical.ICalProperty
import app.myown.core.ical.master
import app.myown.core.ical.overrides
import app.myown.core.ical.recurrenceId
import app.myown.core.ical.touch
import java.time.ZoneId

/** Un invité et sa réponse. [status] : PARTSTAT de la norme (ACCEPTED, DECLINED, TENTATIVE, NEEDS-ACTION). */
data class Attendee(val email: String, val name: String? = null, val status: String = NEEDS_ACTION) {
    val label: String get() = name ?: email

    companion object { const val NEEDS_ACTION = "NEEDS-ACTION" }
}

/**
 * Invités d'un événement (RFC 5545 et 6638). L'appli écrit les participants dans l'événement ;
 * c'est le serveur (Nextcloud par exemple) qui envoie les invitations et transmet les réponses.
 */
internal object Attendees {

    /** Adresse nue et en minuscules d'un `mailto:`. Null pour les autres formes (chemin interne du serveur…). */
    fun email(calAddress: String): String? =
        calAddress.trim().takeIf { it.startsWith("mailto:", ignoreCase = true) }?.substring(7)?.trim()?.lowercase()?.ifEmpty { null }

    fun of(c: ICalComponent): List<Attendee> = c.props("ATTENDEE").map { p ->
        Attendee(email(p.value) ?: p.value, p.param("CN")?.trim('"')?.ifBlank { null }, p.param("PARTSTAT")?.uppercase() ?: Attendee.NEEDS_ACTION)
    }

    fun organizer(c: ICalComponent): String? = c.prop("ORGANIZER")?.let { email(it.value) ?: it.value }

    /** L'invitation de l'utilisateur, ou null s'il n'est pas invité ou s'il organise. [mine] : ses adresses. */
    fun invitation(c: ICalComponent, mine: Set<String>): Attendee? =
        if (organizer(c) in mine) null else of(c).firstOrNull { it.email in mine }

    /** Seul l'organisateur change la liste ; un événement sans organisateur n'a pas encore d'invités. */
    fun canInvite(c: ICalComponent?, mine: Set<String>): Boolean = mine.isNotEmpty() && (c == null || organizer(c).let { it == null || it in mine })

    /** Contrôle volontairement simple : une seule arobase, un domaine avec un point, pas d'espace ni de caractère de structure. */
    fun isValidEmail(s: String): Boolean = Regex("[^\\s@<>,;:\"()\\[\\]\\\\]{1,64}@[^\\s@<>,;:\"()\\[\\]\\\\.]+(\\.[^\\s@<>,;:\"()\\[\\]\\\\.]+)+").matches(s.trim())

    /**
     * Met la liste des invités de [c] à [wanted]. Ceux qui restent gardent leur ligne telle quelle,
     * réponse comprise. Le premier invité fait de l'utilisateur ([me]) l'organisateur.
     */
    fun write(c: ICalComponent, wanted: List<Attendee>, me: String?, myName: String?) {
        val keep = wanted.map { it.email }.toSet()
        c.properties.removeAll { it.name.equals("ATTENDEE", true) && (email(it.value) ?: it.value) !in keep }
        val present = of(c).map { it.email }.toSet()
        wanted.filter { it.email !in present }.forEach { a ->
            c.properties += ICalProperty("ATTENDEE", value = "mailto:" + a.email).apply {
                a.name?.let { setParam("CN", quoted(it)) }
                setParam("CUTYPE", "INDIVIDUAL"); setParam("ROLE", "REQ-PARTICIPANT"); setParam("PARTSTAT", Attendee.NEEDS_ACTION); setParam("RSVP", "TRUE")
            }
        }
        if (wanted.isEmpty()) c.remove("ORGANIZER")
        else if (c.prop("ORGANIZER") == null && me != null) c.properties += ICalProperty("ORGANIZER", value = "mailto:$me").apply { myName?.let { setParam("CN", quoted(it)) } }
    }

    /**
     * Répond à une invitation, pour l'occurrence [rid] ou, si [rid] est null, pour tout l'événement.
     * SEQUENCE ne bouge pas : seul l'organisateur a le droit de la changer.
     */
    fun respond(ics: String, rid: ICalDate?, mine: Set<String>, status: String, zone: ZoneId): String? {
        val cal = ICalParser.parse(ics)
        val master = cal.master("VEVENT") ?: return null
        val targets = if (rid == null) cal.children("VEVENT") else {
            val existing = cal.overrides("VEVENT").firstOrNull { it.recurrenceId?.localDateTime(zone) == rid.localDateTime(zone) }
            listOf(existing ?: EventChanges.exception(master, rid).also { cal.components += it })
        }
        var found = false
        targets.forEach { c ->
            c.props("ATTENDEE").filter { email(it.value) in mine }.forEach { it.setParam("PARTSTAT", status); it.setParam("RSVP", null); found = true }
            c.touch()
        }
        return if (found) cal.serialize() else null
    }

    /** Un nom avec deux-points, virgule ou point-virgule doit être entre guillemets, qui eux sont interdits dedans. */
    private fun quoted(s: String) = s.replace("\"", "'").replace(Regex("\\p{Cntrl}"), " ").let { if (it.any { c -> c in ":;," }) "\"$it\"" else it }
}
