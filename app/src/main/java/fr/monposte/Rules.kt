package fr.monposte

import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** Plage d'écoute, en minutes depuis minuit. */
@Serializable
data class Hours(val open: Int, val close: Int)

@Serializable
data class Schedule(val week: Hours = Hours(450, 1230), val weekend: Hours = Hours(480, 1260)) {
    fun of(day: LocalDate) =
        if (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) weekend else week
}

object Rules {
    private fun at(day: LocalDate, minutes: Int): LocalDateTime = day.atStartOfDay().plusMinutes(minutes.toLong())

    fun inHours(s: Schedule, now: LocalDateTime): Boolean {
        val h = s.of(now.toLocalDate())
        return !now.isBefore(at(now.toLocalDate(), h.open)) && now.isBefore(at(now.toLocalDate(), h.close))
    }

    fun allowed(s: Schedule, now: LocalDateTime, overrideUntil: LocalDateTime?) =
        inHours(s, now) || (overrideUntil != null && now.isBefore(overrideUntil))

    /** Prochaine ouverture strictement après [now]. */
    fun nextOpen(s: Schedule, now: LocalDateTime): LocalDateTime =
        (0L..7L).map { now.toLocalDate().plusDays(it) }.map { at(it, s.of(it).open) }.first { it.isAfter(now) }

    /** Prochain instant où la lecture doit s'arrêter. Une dérogation peut prolonger la fin de journée. */
    fun nextCut(s: Schedule, now: LocalDateTime, overrideUntil: LocalDateTime?): LocalDateTime {
        val over = overrideUntil?.takeIf { it.isAfter(now) }
        if (!inHours(s, now) && over != null && !inHours(s, over)) return over
        val closes = (0L..7L).map { now.toLocalDate().plusDays(it) }.map { at(it, s.of(it).close) }
        val close = closes.first { it.isAfter(now) }
        return if (over != null && over.isAfter(close)) over else close
    }

    /** Prochaine remise à zéro strictement après [today]. Le 31 devient le dernier jour des mois courts. */
    fun nextReset(today: LocalDate, day: Int): LocalDate {
        fun inMonth(d: LocalDate) = d.withDayOfMonth(day.coerceIn(1, d.lengthOfMonth()))
        val here = inMonth(today)
        return if (here.isAfter(today)) here else inMonth(today.withDayOfMonth(1).plusMonths(1))
    }

    fun daysUntil(today: LocalDate, date: LocalDate) = ChronoUnit.DAYS.between(today, date).toInt()
}

/** Compteur local des livres audio : Spotify ne donne pas le temps restant aux apps. */
@Serializable
data class BookMeter(
    val includedMin: Int = 720,
    val resetDay: Int = 1,
    val usedMs: Long = 0,
    /** Date de la prochaine remise à zéro, ISO. Vide tant que rien n'est réglé. */
    val nextReset: String = "",
) {
    val leftMs get() = (includedMin * 60_000L - usedMs).coerceAtLeast(0)

    fun rolled(today: LocalDate): BookMeter {
        if (nextReset.isEmpty()) return copy(nextReset = Rules.nextReset(today, resetDay).toString())
        return if (today.isBefore(LocalDate.parse(nextReset))) this
        else copy(usedMs = 0, nextReset = Rules.nextReset(today, resetDay).toString())
    }

    fun plus(ms: Long) = copy(usedMs = usedMs + ms)
    fun withLeft(min: Int) = copy(usedMs = (includedMin - min.coerceIn(0, includedMin)) * 60_000L)
    fun withReset(day: Int, today: LocalDate) = copy(resetDay = day, nextReset = Rules.nextReset(today, day).toString())
}

data class Episode(
    val id: String, val uri: String, val title: String, val image: String, val date: String,
    val durationMs: Long, val done: Boolean, val resumeMs: Long, val playable: Boolean,
    val showId: String = "", val showTitle: String = "",
)

object Feed {
    const val NEW_DAYS = 30L

    /** Du plus récent au plus ancien, sans les épisodes verrouillés. */
    fun visible(list: List<Episode>) = list.filter { it.playable }.sortedByDescending { it.date }

    fun isNew(e: Episode, today: LocalDate): Boolean {
        val day = runCatching { LocalDate.parse(e.date) }.getOrNull() ?: return false
        return !e.done && !day.isAfter(today) && !day.isBefore(today.minusDays(NEW_DAYS))
    }

    fun news(shows: List<List<Episode>>, today: LocalDate) = visible(shows.flatten()).filter { isNew(it, today) }
}

/** Lien partagé depuis Spotify : https://open.spotify.com/intl-fr/show/ID?si=… */
fun parseSpotifyLink(text: String): Pair<String, String>? =
    Regex("""(?:open\.spotify\.com/(?:intl-[a-z-]+/)?|spotify:)(artist|playlist|album|show|audiobook)[/:]([A-Za-z0-9]{10,40})""")
        .find(text)?.let { it.groupValues[1] to it.groupValues[2] }

fun hm(ms: Long): String { val m = ms / 60_000; return if (m < 60) "$m min" else "${m / 60} h ${(m % 60).toString().padStart(2, '0')}" }
fun clock(min: Int) = "${min / 60} h ${(min % 60).toString().padStart(2, '0')}"
private val MONTHS = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre", "octobre", "novembre", "décembre")
fun frDate(d: LocalDate) = "${if (d.dayOfMonth == 1) "1er" else d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
fun frDate(iso: String) = runCatching { frDate(LocalDate.parse(iso)) }.getOrDefault("")
