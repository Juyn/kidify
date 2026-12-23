package fr.monposte

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class RulesTest {
    private val s = Schedule()
    private fun t(x: String) = LocalDateTime.parse(x) // le 23/12/2026 est un mercredi

    @Test fun bornesDeLaJournee() {
        assertFalse(Rules.allowed(s, t("2026-12-23T07:29:59"), null))
        assertTrue(Rules.allowed(s, t("2026-12-23T07:30"), null))
        assertTrue(Rules.allowed(s, t("2026-12-23T20:29:59"), null))
        assertFalse(Rules.allowed(s, t("2026-12-23T20:30"), null))
    }

    @Test fun horairesDuWeekend() {
        assertFalse(Rules.allowed(s, t("2026-12-26T07:45"), null))
        assertTrue(Rules.allowed(s, t("2026-12-26T20:45"), null))
    }

    @Test fun derogation() {
        val until = t("2026-12-23T21:15")
        assertTrue(Rules.allowed(s, t("2026-12-23T21:14"), until))
        assertFalse(Rules.allowed(s, t("2026-12-23T21:15"), until))
        assertEquals(until, Rules.nextCut(s, t("2026-12-23T20:45"), until))
    }

    @Test fun derogationApresMinuit() {
        val until = t("2026-12-24T00:30")
        assertTrue(Rules.allowed(s, t("2026-12-24T00:10"), until))
        assertEquals(until, Rules.nextCut(s, t("2026-12-23T23:30"), until))
    }

    @Test fun derogationQuiTraverseLOuverture() {
        assertEquals(t("2026-12-24T20:30"), Rules.nextCut(s, t("2026-12-24T07:15"), t("2026-12-24T07:45")))
    }

    @Test fun prochaineCoupureEtOuverture() {
        assertEquals(t("2026-12-23T20:30"), Rules.nextCut(s, t("2026-12-23T10:00"), null))
        assertEquals(t("2026-12-24T20:30"), Rules.nextCut(s, t("2026-12-23T20:30"), null))
        assertEquals(t("2026-12-24T07:30"), Rules.nextOpen(s, t("2026-12-23T20:30")))
        assertEquals(t("2026-12-26T08:00"), Rules.nextOpen(s, t("2026-12-25T22:00")))
    }

    @Test fun remiseAZero() {
        assertEquals(LocalDate.parse("2027-01-14"), Rules.nextReset(LocalDate.parse("2026-12-23"), 14))
        assertEquals(LocalDate.parse("2027-01-14"), Rules.nextReset(LocalDate.parse("2026-12-14"), 14))
        assertEquals(LocalDate.parse("2027-02-28"), Rules.nextReset(LocalDate.parse("2027-01-31"), 31))
        assertEquals(LocalDate.parse("2027-03-31"), Rules.nextReset(LocalDate.parse("2027-02-28").plusDays(1), 31))
        assertEquals(22, Rules.daysUntil(LocalDate.parse("2026-12-23"), LocalDate.parse("2027-01-14")))
    }

    @Test fun compteur() {
        val m = BookMeter().withReset(14, LocalDate.parse("2026-12-23")).withLeft(260)
        assertEquals("4 h 20", hm(m.leftMs))
        assertEquals("4 h 19", hm(m.plus(60_000).leftMs))
        assertEquals(m, m.rolled(LocalDate.parse("2027-01-13")))
        val r = m.rolled(LocalDate.parse("2027-01-14"))
        assertEquals(0, r.usedMs); assertEquals("2027-02-14", r.nextReset)
        assertEquals(0, m.plus(99_999_999).leftMs)
    }

    private fun e(id: String, date: String, done: Boolean = false, ok: Boolean = true) =
        Episode(id, "spotify:episode:$id", id, "", date, 1, done, 0, ok)

    @Test fun nouveautes() {
        val a = listOf(e("a1", "2026-12-02", done = true), e("a2", "2026-12-16"), e("a3", "2026-12-09"))
        val b = listOf(e("b1", "2026-12-20"), e("b2", "2026-12-21", ok = false), e("b3", "2026-10-01"), e("b4", "2019"))
        assertEquals(listOf("b1", "a2", "a3"), Feed.news(listOf(a, b), LocalDate.parse("2026-12-23")).map { it.id })
        assertEquals(listOf("a2", "a3", "a1"), Feed.visible(a).map { it.id })
    }

    @Test fun liens() {
        assertEquals("show" to "4rOoJ6Egrf8K2IrywzwOMk", parseSpotifyLink("Écoute https://open.spotify.com/intl-fr/show/4rOoJ6Egrf8K2IrywzwOMk?si=x"))
        assertEquals("album" to "4rOoJ6Egrf8K2IrywzwOMk", parseSpotifyLink("spotify:album:4rOoJ6Egrf8K2IrywzwOMk"))
        assertNull(parseSpotifyLink("https://example.com/show/4rOoJ6Egrf8K2IrywzwOMk"))
    }
}
