package app.unichat.service;

import app.unichat.api.CloudSync;

import app.unichat.support.I18n;
import app.unichat.support.Formats;
import org.junit.jupiter.api.Test;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the cloud is doing, in words for the tray's menu and the gear, and how far for their ring. */
class CloudTextsTest {
    private static final Instant NOW = Instant.parse("2026-11-10T12:00:00Z");
    /** The core's clock: its time and its zone. */
    private static final java.time.Clock AT = java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC);
    /** What the cloud says when nothing moves ({@code CloudSync.Moving.NONE}). */
    private static final CloudSync.Moving NOTHING_MOVING = new CloudSync.Moving(0, null, java.util.Map.of(), List.of());

    private static CloudSync.Status uploading(int done, int total, long sent, long size, long speed) {
        return new CloudSync.Status(true, NOW, null, 5, 9, new CloudSync.Activity(CloudSync.Step.UPLOADING, done, total, "foto.jpg", sent, size, speed),
                0, null, 0, null);
    }

    @Test
    void whileUploadingWhatHowFastTheFileAndHowManyAreLeft() {
        List<String> lines = CloudTexts.menuLines(uploading(2, 12, 450, 1000, 2_400_000), AT);
        assertEquals("Nube: subiendo 3 de 12 · " + Formats.fileSize(2_400_000) + "/s", lines.get(0));
        assertEquals("foto.jpg — 45 %", lines.get(1));
        assertEquals("Faltan 10", lines.get(2));
    }

    @Test
    void theRingIsTheFilesDoneAndTheOneGoing() {
        assertEquals((2 + 0.45) / 12, CloudTexts.ring(uploading(2, 12, 450, 1000, 0)), 1e-9);
        assertTrue(Double.isNaN(CloudTexts.ring(new CloudSync.Status(true, NOW, null, 0, 0))), "nothing going up: no ring");
        CloudSync.Status settings = new CloudSync.Status(true, NOW, null, 0, 0, new CloudSync.Activity(CloudSync.Step.SETTINGS, 0, 0, null), 0, null, 0, null);
        assertTrue(Double.isNaN(CloudTexts.ring(settings)), "only files going up fill it");
    }

    /** An account whose first round isn't over: connected, being checked, never "hasn't synced" (read as not connected). */
    @Test
    void aFirstRoundIsConnectedAndChecking() {
        CloudSync.Status first = new CloudSync.Status(true, null, null, 0, 0);
        assertTrue(first.checking());
        assertEquals("Conectada · revisando la cuenta por primera vez…", CloudTexts.status(first, AT));
        assertEquals(List.of("Nube: conectada, revisando la cuenta por primera vez…"), CloudTexts.menuLines(first, AT));
        CloudSync.Status settings = new CloudSync.Status(true, null, null, 0, 0, new CloudSync.Activity(CloudSync.Step.SETTINGS, 0, 0, null), 0, null, 0, null);
        assertEquals("Revisando tus ajustes y las opciones de los chats…", CloudTexts.status(settings, AT), "a step going on says itself");
        assertFalse(new CloudSync.Status(true, null, "sin red", 0, 0).checking(), "a first round that failed says why");
        assertFalse(new CloudSync.Status(true, NOW, null, 0, 0).checking());
        assertFalse(CloudSync.Status.OFF.checking(), "no account");
        assertEquals("Todavía no ha sincronizado.", CloudTexts.status(CloudSync.Status.OFF, AT));
    }

    @Test
    void whenIdleHowItWentAndWhatsWaiting() {
        CloudSync.Status idle = new CloudSync.Status(true, NOW.minusSeconds(120), null, 28, 3, null, 2, NOW.plusSeconds(300), 1, null);
        List<String> lines = CloudTexts.menuLines(idle, AT);
        assertEquals("Nube: al día · hace 2 min", lines.get(0));
        assertTrue(lines.get(1).startsWith("3 esperando · 2 reintentando"), lines.toString());
        assertEquals(3, lines.size(), "and the one that differs: " + lines);
        assertEquals(List.of(), CloudTexts.menuLines(new CloudSync.Status(false, null, null, 0, 0), AT), "no account: nothing in the menu");
    }

    @Test
    void mediaWaitingForBeingSeenIsSaidInTheTrayAndInNube() {
        String line = "Las fotos y videos esperan mientras la ventana de Unichat está cerrada";
        CloudSync.Status paused = new CloudSync.Status(true, NOW, null, 0, 2, null, 0, null, 0, null, CloudSync.VaultState.LOCKED, NOTHING_MOVING, null, true);
        List<String> lines = CloudTexts.menuLines(paused, AT);
        assertTrue(lines.contains(line), "the tray: " + lines);
        assertTrue(lines.indexOf(line) < lines.indexOf("Bóveda: no está abierta en este equipo, no sube nada personal."), "before the vault's: " + lines);
        assertTrue(CloudTexts.status(paused, AT).contains("\n" + line), "Ajustes → Nube");
        CloudSync.Status going = new CloudSync.Status(true, NOW, null, 0, 2, null, 0, null, 0, null, CloudSync.VaultState.NONE, NOTHING_MOVING, null, false);
        assertFalse(CloudTexts.menuLines(going, AT).contains(line), "not paused: not said");
        assertFalse(CloudTexts.status(going, AT).contains(line));
    }

    /** {@code moving} null: nothing moving, as the cloud says it ({@code Moving.NONE}). */
    private static CloudSync.Status vault(CloudSync.VaultState state, CloudSync.@Nullable Moving moving, CloudSync.@Nullable Notice notice) {
        return new CloudSync.Status(true, NOW, null, 0, 0, null, 0, null, 0, null, state, moving == null ? NOTHING_MOVING : moving, notice);
    }

    @Test
    void theVaultsStateHereIsSaidWhereverTheCloudIs() {
        assertEquals(List.of("Bóveda: no está abierta en este equipo, no sube nada personal."),
                CloudTexts.vaultLines(vault(CloudSync.VaultState.LOCKED, null, null), NOW));
        assertEquals(List.of("Bóveda: este equipo sigue sin ella."), CloudTexts.vaultLines(vault(CloudSync.VaultState.DECLINED, null, null), NOW));
        assertEquals(List.of("Bóveda: este equipo fue quitado de ella, no se envía nada."),
                CloudTexts.vaultLines(vault(CloudSync.VaultState.REMOVED, null, null), NOW));
        assertEquals(List.of("Bóveda: cambió de una forma que este equipo no reconoce, no se envía nada nuevo."),
                CloudTexts.vaultLines(vault(CloudSync.VaultState.UNRECOGNIZED, null, null), NOW));
        assertEquals(List.of("Bóveda: ya no está en tu nube y nada dice que se apagó, no se envía nada personal."),
                CloudTexts.vaultLines(vault(CloudSync.VaultState.MISSING, null, null), NOW));
        assertEquals(List.of(), CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, null, null), NOW), "open, with nothing to say");
        assertEquals(List.of(), CloudTexts.vaultLines(vault(CloudSync.VaultState.NONE, null, null), NOW));
        CloudSync.Status locked = vault(CloudSync.VaultState.LOCKED, null, null);
        assertTrue(CloudTexts.status(locked, AT).endsWith("\nBóveda: no está abierta en este equipo, no sube nada personal."), "in Ajustes → Nube");
        assertTrue(CloudTexts.menuLines(locked, AT).contains("Bóveda: no está abierta en este equipo, no sube nada personal."), "and the tray");
    }

    @Test
    void whatMovedInAndWhoStillSendsPlainByName() {
        CloudSync.Moving moving = new CloudSync.Moving(4, NOW.minusSeconds(180), new java.util.LinkedHashMap<>(java.util.Map.of("m1", "Viejo")), List.of());
        assertEquals(List.of("4 archivos pasaron a la bóveda (hace 3 min)", "Viejo usa una versión sin bóveda: actualízalo."),
                CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, moving, null), NOW));
        CloudSync.Moving unnamed = new CloudSync.Moving(0, null, java.util.Map.of("m2", ""), List.of());
        assertEquals(List.of("Un equipo sin nombre usa una versión sin bóveda: actualízalo."),
                CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, unnamed, null), NOW));
    }

    @Test
    void partsThatDidntOpenAreNamedAsThePersonKnowsThem() {
        CloudSync.Notice n = new CloudSync.Notice(List.of(CloudSync.Part.SECRETS), List.of(CloudSync.Part.TRANSCRIPTS, CloudSync.Part.PINNED),
                java.util.Map.of("m1", "Portátil"), java.util.Map.of());
        List<String> lines = CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, null, n), NOW);
        assertEquals(3, lines.size(), lines.toString());
        assertTrue(lines.get(0).contains("tus llaves") && lines.get(0).contains("subió la de este equipo"), lines.get(0));
        assertTrue(lines.get(1).contains("las transcripciones de las notas de voz, los mensajes fijados"), lines.get(1));
        assertTrue(lines.get(2).contains("(Portátil)"), lines.get(2));
    }

    @Test
    void aFilePutInPlainThatOnlyTheVaultCarriesCanBeDeleted() {
        CloudSync.Moving moving = new CloudSync.Moving(0, null, java.util.Map.of(), List.of("Unichat/Settings/unichat-sessions.json"));
        assertEquals(List.of("Unichat/Settings/unichat-sessions.json está sin cifrar en tu almacenamiento, fuera de la bóveda: "
                + "Unichat no lo usa y puedes borrarlo allí."), CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, moving, null), NOW));
    }

    @Test
    void theSessionsPartIsNamedAsThePersonKnowsIt() {
        CloudSync.Notice n = new CloudSync.Notice(List.of(), List.of(CloudSync.Part.SESSIONS), java.util.Map.of(), java.util.Map.of());
        List<String> lines = CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, null, n), NOW);
        assertTrue(lines.get(0).contains("los inicios de sesión de las redes"), lines.get(0));
    }

    @Test
    void aComputersFileThatDidntOpenIsNamed() {
        CloudSync.Notice n = new CloudSync.Notice(List.of(), List.of(), java.util.Map.of(), java.util.Map.of("m1", "Portátil"));
        assertEquals(List.of(I18n.t("settings.vault.line.computerDamaged", "Portátil")), CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, null, n), NOW));
    }

    @Test
    void aComputersNameFromTheAccountIsShownAsOnePlainLine() {
        String nasty = "Viejo\nfalso\u202Etxt\u200F\u200B.exe" + "z".repeat(200);
        CloudSync.Moving moving = new CloudSync.Moving(0, null, java.util.Map.of("m1", nasty), List.of());
        List<String> lines = CloudTexts.vaultLines(vault(CloudSync.VaultState.OPEN, moving, null), NOW);
        assertEquals(1, lines.size());
        String line = lines.get(0);
        assertTrue(line.startsWith("Viejo falso txt.exe"), line);
        assertTrue(line.chars().noneMatch(ch -> ch == 0x200F || ch == 0x200B), "no invisible marks");
        assertTrue(!line.contains("\n") && !line.contains("\u202E"), "no line break nor text turned around");
        assertTrue(line.length() < 120, "not 200 characters of it: " + line.length());
        assertTrue(CloudTexts.menuLines(vault(CloudSync.VaultState.OPEN, moving, null), AT).contains(line), "the tray says it the same, cleaned");
    }

    /** "Recuperar desde la nube" ticks only what opened: a part of the vault that didn't (left, or replaced by this computer's) is marked. */
    @Test
    void whatCameFromTheVaultMarksWhatDidntOpen() {
        CloudSync.Notice n = new CloudSync.Notice(List.of(CloudSync.Part.PINNED), List.of(CloudSync.Part.SESSIONS, CloudSync.Part.AI, CloudSync.Part.LIBRARY),
                java.util.Map.of("m", "Portátil"), java.util.Map.of());
        assertEquals(List.of(new CloudTexts.Came("settings", true), new CloudTexts.Came("ai", false), new CloudTexts.Came("library", false),
                new CloudTexts.Came("texts", false),
                new CloudTexts.Came("secrets", true), new CloudTexts.Came("pinned", false), new CloudTexts.Came("transcripts", true),
                new CloudTexts.Came("sessions", false), new CloudTexts.Came("written", true)), CloudTexts.came(true, false, false, n));
        assertTrue(CloudTexts.came(true, false, false, null).stream().allMatch(CloudTexts.Came::opened), "nothing said: all came");
        assertEquals(List.of(new CloudTexts.Came("settings", true), new CloudTexts.Came("ai", true), new CloudTexts.Came("library", true)),
                CloudTexts.came(false, true, false, null),
                "without a vault, what its switches send plain");
        assertEquals("✗ Sesiones de tus redes por cookies o token: no se pudo abrir en la bóveda",
                CloudTexts.cameLine(new CloudTexts.Came("sessions", false)));
        assertEquals("✓ Mensajes fijados", CloudTexts.cameLine(new CloudTexts.Came("pinned", true)));
        assertEquals("✓ Tus stickers, GIF y emoji favoritos y recientes", CloudTexts.cameLine(new CloudTexts.Came("library", true)));
        assertEquals("✓ Lo que escribiste: borradores y las correcciones de las que aprendió la IA", CloudTexts.cameLine(new CloudTexts.Came("written", true)));
    }

    /** The next try's time is said in the core's zone (its clock's), in Ajustes → Nube and the tray alike. */
    @Test
    void theNextTryIsSaidInTheCoresZone() {
        CloudSync.Status s = new CloudSync.Status(true, NOW, null, 5, 0, null, 2, NOW.plusSeconds(30 * 60), 0, null);
        java.time.Clock tokyo = java.time.Clock.fixed(NOW, java.time.ZoneId.of("Asia/Tokyo"));
        assertTrue(CloudTexts.status(s, AT).contains("12:30"), CloudTexts.status(s, AT));
        assertTrue(CloudTexts.status(s, tokyo).contains("21:30"), CloudTexts.status(s, tokyo));
        assertTrue(String.join("\n", CloudTexts.menuLines(s, tokyo)).contains("21:30"));
    }
}
