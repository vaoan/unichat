package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FormatsTest {
    private static final Instant NOW = Instant.parse("2026-10-26T15:00:00Z"); // Monday

    @Test
    void aBadgeShowsTheCountUpTo99() {
        assertEquals("0", Formats.badge(0));
        assertEquals("99", Formats.badge(99));
        assertEquals("99+", Formats.badge(100));
    }

    @Test
    void listStamp() {
        assertEquals("14:05", Formats.listStamp(Instant.parse("2026-10-26T14:05:00Z"), NOW, ZoneOffset.UTC));
        assertEquals("Ayer", Formats.listStamp(Instant.parse("2026-10-25T09:00:00Z"), NOW, ZoneOffset.UTC));
        assertEquals("jue", Formats.listStamp(Instant.parse("2026-10-22T09:00:00Z"), NOW, ZoneOffset.UTC));
        assertEquals("3/2/26", Formats.listStamp(Instant.parse("2026-02-03T09:00:00Z"), NOW, ZoneOffset.UTC));
        assertEquals("", Formats.listStamp(Instant.EPOCH, NOW, ZoneOffset.UTC));
    }

    @Test
    void daySeparator() {
        assertEquals("Hoy", Formats.daySeparator(NOW, NOW, ZoneOffset.UTC));
        assertEquals("Martes, 3 de febrero", Formats.daySeparator(Instant.parse("2026-02-03T09:00:00Z"), NOW, ZoneOffset.UTC));
        assertEquals("Miércoles, 3 de diciembre de 2025", Formats.daySeparator(Instant.parse("2025-12-03T09:00:00Z"), NOW, ZoneOffset.UTC));
    }

    @Test
    void initialsSizesTyping() {
        assertEquals("AM", Formats.initials("Ana María"));
        assertEquals("D", Formats.initials("#desarrollo"));
        assertEquals("?", Formats.initials("  "));
        assertEquals("1.5 MB", Formats.fileSize(1572864));
        assertEquals("Ana y Luis están escribiendo…", Formats.typing(List.of("Ana", "Luis")));
    }

    @Test
    void accountShortNames() {
        assertEquals("33", Formats.accountShort("+57 300 111 2233"));
        assertEquals("00", Formats.accountShort("16505550000"));
        assertEquals("T", Formats.accountShort("Trabajo"));
        assertEquals("AP", Formats.accountShort("Ana Pérez"));
        assertEquals("H", Formats.accountShort("@hector"));
        assertEquals("?", Formats.accountShort(null));
    }

    @Test
    void englishDatesAndTyping() {
        I18n.use("en");
        try {
            assertEquals("Today", Formats.daySeparator(NOW, NOW, ZoneOffset.UTC));
            assertEquals("Yesterday", Formats.daySeparator(Instant.parse("2026-10-25T09:00:00Z"), NOW, ZoneOffset.UTC));
            assertEquals("Yesterday", Formats.listStamp(Instant.parse("2026-10-25T09:00:00Z"), NOW, ZoneOffset.UTC));
            assertEquals("Thu", Formats.listStamp(Instant.parse("2026-10-22T09:00:00Z"), NOW, ZoneOffset.UTC));
            assertEquals("Tuesday, February 3", Formats.daySeparator(Instant.parse("2026-02-03T09:00:00Z"), NOW, ZoneOffset.UTC));
            assertEquals("Wednesday, December 3, 2025", Formats.daySeparator(Instant.parse("2025-12-03T09:00:00Z"), NOW, ZoneOffset.UTC));
            assertEquals("Ana and Luis are typing…", Formats.typing(List.of("Ana", "Luis")));
        } finally {
            I18n.use("es");
        }
    }

    @Test
    void aFavoriteShowsTheFirstNameUnlessItIsTooShortToSaySomething() {
        assertEquals("Andrés", Formats.favoriteName("Andrés Mejía"));
        assertEquals("desarrollo", Formats.favoriteName("#desarrollo"));
        assertEquals("Nyx", Formats.favoriteName("Nyx"));
        assertEquals("La Fiera de Cali", Formats.favoriteName("La Fiera de Cali"), "\"La\" says nothing: the whole name, cut by the tile");
        assertEquals("Gaming", Formats.favoriteName("Gaming • #general"));
    }

    @Test
    void theClockReadsLikeAClock() {
        assertEquals("0:00", Formats.clock(0));
        assertEquals("1:05", Formats.clock(65));
        assertEquals("10:05", Formats.clock(605));
        assertEquals("1:02:05", Formats.clock(3725));
        assertEquals("0:00", Formats.clock(Double.NaN));
    }

    @Test
    void howLongAgoInWords() {
        assertEquals("justo ahora", Formats.ago(NOW.minusSeconds(30), NOW));
        assertEquals("justo ahora", Formats.ago(NOW.plusSeconds(90), NOW), "a clock a little ahead is now, never a negative time");
        assertEquals("hace 1 minuto", Formats.ago(NOW.minusSeconds(60), NOW));
        assertEquals("hace 59 minutos", Formats.ago(NOW.minusSeconds(59 * 60), NOW));
        assertEquals("hace 1 hora", Formats.ago(NOW.minusSeconds(3600), NOW));
        assertEquals("hace 3 días", Formats.ago(NOW.minusSeconds(3 * 24 * 3600), NOW));
        I18n.use("en");
        try {
            assertEquals("just now", Formats.ago(NOW, NOW));
            assertEquals("1 day ago", Formats.ago(NOW.minusSeconds(24 * 3600), NOW));
        } finally {
            I18n.use("es");
        }
    }

    /** A picture without one takes its colour from its seed: the same in every window, one of the palette's. */
    @Test
    void aSeedAlwaysHasTheSameColour() {
        assertEquals(Formats.color("!room:x"), Formats.color("!room:x"));
        assertTrue(Formats.color("!room:x").matches("#[0-9A-F]{6}"), Formats.color("!room:x"));
        assertTrue(java.util.stream.IntStream.range(0, 50).mapToObj(i -> Formats.color("seed" + i)).distinct().count() > 1,
                "seeds share the palette");
    }

    /**
     * A sender's name is text on a light bubble: never a picture's yellow (1.8:1 on white), each about 3:1 at least, and
     * as each person's name was coloured before the palettes were one.
     */
    @Test
    void aNamesColourReadsOnALightBubble() {
        for (int i = 0; i < 200; i++) {
            String c = Formats.nameColor("@someone" + i + ":x");
            assertTrue(contrastOnWhite(c) >= 2.9, c + " is " + contrastOnWhite(c) + ":1 on white");
        }
        assertEquals("#D6409F", Formats.nameColor(seedAt(0)), "the same colour as before for the same person");
    }

    /** A seed whose hash falls on the palette's {@code i}th colour. */
    private static String seedAt(int i) {
        for (int n = 0; ; n++) if (Math.floorMod(("@p" + n).hashCode(), 8) == i) return "@p" + n;
    }

    private static double contrastOnWhite(String hex) {
        double l = 0;
        double[] weights = {0.2126, 0.7152, 0.0722};
        for (int k = 0; k < 3; k++) {
            double x = app.unichat.Present.of(Numbers.intOf(hex.substring(1 + 2 * k, 3 + 2 * k), 16)) / 255.0;
            l += weights[k] * (x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4));
        }
        return 1.05 / (l + 0.05);
    }

    /** A day is said where the zone given is (the core's), never the computer's own. */
    @Test
    void aDayIsTheZonesDay() {
        Instant late = Instant.parse("2026-02-03T23:30:00Z");
        assertTrue(Formats.day(late, ZoneOffset.UTC).startsWith("3 "), Formats.day(late, ZoneOffset.UTC));
        assertTrue(Formats.day(late, java.time.ZoneId.of("Asia/Tokyo")).startsWith("4 "));
        assertTrue(Formats.day(late, ZoneOffset.UTC).endsWith(" 2026"));
    }

    @Test
    void aDayAndItsTimeAreSaidWhereTheZoneIs() {
        java.util.Locale before = I18n.locale();
        try {
            I18n.use("en");
            assertEquals("25 Oct 2026, 22:04", Formats.dateTime(Instant.parse("2026-10-26T03:04:05Z"), java.time.ZoneId.of("America/Bogota")));
        } finally {
            I18n.use(before.getLanguage());
        }
    }
}
