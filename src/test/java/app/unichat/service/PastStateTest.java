package app.unichat.service;


import org.junit.jupiter.api.Test;
import org.jspecify.annotations.Nullable;

import java.time.LocalDate;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** "Lo anterior" says what it's doing and where it is, not just "Buscando…". */
class PastStateTest {
    private static final ZoneId ZONE = ZoneId.of("America/Bogota");
    private static final java.time.Instant NOV_3 = LocalDate.of(2026, 11, 3).atTime(12, 0).atZone(ZONE).toInstant();

    private static Saving.Exploring running(Saving.Doing doing, @Nullable String what) {
        return new Saving.Exploring(true, NOV_3, false, 8, 2, 120, new Saving.Now(doing, NOV_3, what));
    }

    @Test
    void whileRunningItSaysWhatAndWhereAndHowMany() {
        assertEquals("Revisando los mensajes del 3 nov 2026\n120 mensajes revisados · 8 guardados · 2 ya no estaban",
                TaskLines.pastState(running(Saving.Doing.LOOKING, null), ZONE));
        assertEquals("Descargando IMG_3944.MOV (del 3 nov 2026)\n120 mensajes revisados · 8 guardados · 2 ya no estaban",
                TaskLines.pastState(running(Saving.Doing.DOWNLOADING, "IMG_3944.MOV"), ZONE));
        assertEquals("Pidiendo al servidor los mensajes de antes del 3 nov 2026…\n120 mensajes revisados · 8 guardados · 2 ya no estaban",
                TaskLines.pastState(running(Saving.Doing.ASKING_OLDER, null), ZONE));
    }

    @Test
    void whenOverItSaysHowFarItGot() {
        assertEquals("Revisado hasta el principio.\n120 mensajes revisados · 8 guardados · 2 ya no estaban",
                TaskLines.pastState(new Saving.Exploring(false, NOV_3, true, 8, 2, 120, null), ZONE));
        assertEquals("", TaskLines.pastState(new Saving.Exploring(false, null, false, 0, 0, 0, null), ZONE));
    }

    @Test
    void aDownloadSaysHowMuchHasArrived() {
        Saving.Exploring e = new Saving.Exploring(true, NOV_3, false, 8, 2, 120,
                new Saving.Now(Saving.Doing.DOWNLOADING, NOV_3, "IMG_3944.MOV", 0.45));
        assertEquals("Descargando IMG_3944.MOV (del 3 nov 2026) · 45 %\n120 mensajes revisados · 8 guardados · 2 ya no estaban",
                TaskLines.pastState(e, ZONE));
    }
}
