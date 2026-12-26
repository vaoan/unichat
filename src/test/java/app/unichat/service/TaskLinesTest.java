package app.unichat.service;

import app.unichat.api.Bars.TaskAction;
import app.unichat.api.Bars.TaskLine;
import app.unichat.api.Protection;
import app.unichat.api.ProtectionLevel;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.ArchiveWaking.Step;
import app.unichat.service.ArchiveWaking.Waking;
import app.unichat.service.OlderChats.Answer;
import app.unichat.service.OlderChats.Loading;
import app.unichat.service.OlderChats.Stage;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import app.unichat.Present;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What each task bar says, the same words the Java bars said (the tests run in Spanish). */
class TaskLinesTest {
    private static final UploadQueue.Upload PHOTO = new UploadQueue.Upload("!c", Path.of("IMG_0019.webp"), null, SendAs.DOCUMENT);

    private static UploadQueue.Status status(double progress, int retries, UploadQueue.Phase phase, long retryAt) {
        return new UploadQueue.Status(PHOTO, 32, 0, 1288, progress, retries, phase, retryAt, -1, null);
    }

    private static Chat chat(String title) {
        Chat c = new Chat("!c");
        c.setTitle(title);
        c.setNetwork(Network.TELEGRAM);
        return c;
    }

    @Test
    void anUploadSaysWhereHowFarAndWhen() {
        assertEquals("subiendo 45 %", TaskLines.stage(status(0.459, 0, UploadQueue.Phase.UPLOADING, 0), "Telegram", 0));
        assertEquals("esperando a que Telegram la reciba…", TaskLines.stage(status(1, 0, UploadQueue.Phase.DELIVERING, 0), "Telegram", 0));
        assertEquals("esperando a que la red la reciba…", TaskLines.stage(status(1, 0, UploadQueue.Phase.DELIVERING, 0), "", 0));
        assertEquals("falló 2 veces · reintento en 25 s", TaskLines.stage(status(0, 2, UploadQueue.Phase.RETRYING, 25_000), "Telegram", 0));
        assertEquals("subiendo 10 % · intento 3", TaskLines.stage(status(0.1, 2, UploadQueue.Phase.UPLOADING, 0), "Telegram", 0));
        assertEquals("falta menos de un minuto", TaskLines.eta(20_000));
        assertEquals("faltan ~12 min", TaskLines.eta(12 * 60_000));
        assertEquals("faltan ~1 h 20 min", TaskLines.eta(80 * 60_000));
        assertEquals("", TaskLines.eta(-1));
        assertEquals("2 %", TaskLines.percent(0.025));
        assertEquals("99 %", TaskLines.percent(0.996), "100 only when all is done");
        assertEquals("100 %", TaskLines.percent(1));

        UploadQueue.Status going = new UploadQueue.Status(PHOTO, 2, 1, 5, 0.5, 0, UploadQueue.Phase.UPLOADING, 0, 12 * 60_000, null);
        TaskLine line = Present.of(TaskLines.uploads(going, chat("Familia"), TaskLines.kind(PHOTO.file()), 0));
        assertEquals(TaskLines.UPLOADS, line.id());
        assertEquals("Enviando 4 de 5 · 2 enviadas · 1 no se pudo enviar", line.what());
        assertEquals("IMG_0019.webp", line.detail());
        assertEquals("a Familia", line.where());
        assertEquals("Ir al chat Familia", line.whereA11y());
        assertEquals("!c", line.chatId());
        assertEquals("subiendo 50 %", line.stage());
        assertEquals("70 %", line.count());
        assertEquals("faltan ~12 min", line.countDetail());
        assertEquals(0.7, Present.of(line.done()), 1e-9);
        assertEquals("image", line.icon());
        assertEquals(PHOTO.file(), line.picture(), "a picture going up is shown");
        assertEquals("Enviando el archivo 4 de 5 a Familia, 70 %. subiendo 50 %. faltan ~12 min", line.a11y());
        assertEquals(List.of(new TaskAction("cancel", "Cancelar los que faltan", "Cancelar los que faltan", true)), line.actions());

        UploadQueue.Upload video = new UploadQueue.Upload("!c", Path.of("clip.mp4"), null, SendAs.AS_IS);
        TaskLine film = Present.of(TaskLines.uploads(new UploadQueue.Status(video, 0, 0, 1, 0, 0, UploadQueue.Phase.UPLOADING, 0, -1, null), null, TaskLines.kind(video.file()), 0));
        assertEquals("video", film.icon());
        assertNull(film.picture(), "only a picture is shown as itself");
        assertEquals("", film.countDetail(), "no time left known yet");

        TaskLine done = Present.of(TaskLines.uploads(new UploadQueue.Status(null, 4, 1, 5, 0, 0, UploadQueue.Phase.UPLOADING, 0, 0, "Demasiado largo"), null, "", 0));
        assertEquals("Enviados 4 de 5 · 1 no se pudo enviar", done.what());
        assertEquals("Demasiado largo", done.detail(), "why one couldn't go as asked");
        assertEquals("failed", done.icon());
        assertEquals("Enviados 4 de 5 · 1 no se pudo enviar. Demasiado largo", done.a11y());
        assertEquals(List.of("close"), done.actions().stream().map(TaskAction::id).toList());
        assertNull(TaskLines.uploads(UploadQueue.Status.IDLE, null, "", 0), "nothing going: no line");
    }

    @Test
    void exploringSaysWhatItLookedAt() {
        Instant nov3 = Instant.parse("2026-11-03T15:00:00Z");
        Saving.Exploring e = new Saving.Exploring(true, nov3, false, 8, 2, 120, new Saving.Now(Saving.Doing.DOWNLOADING, nov3, "IMG_3944.MOV", 0.45));
        TaskLine line = Present.of(TaskLines.exploring(List.of("!c", "!d"), "!c", chat("Familia"), e, java.time.ZoneOffset.UTC));
        assertEquals("Buscando lo anterior en", line.what());
        assertEquals("Familia (y 1 más)", line.where());
        assertEquals("!c", line.chatId());
        assertTrue(line.stage().contains("IMG_3944.MOV") && line.stage().contains("45 %") && line.stage().contains("120 mensajes revisados"), line.stage());
        assertFalse(line.stage().contains("\n"), "one line on the bar");
        assertEquals(0.45, Present.of(line.done()), 1e-9);
        assertEquals(List.of(new TaskAction("stop:!c", "Detener", "Detener la búsqueda en Familia", true)), line.actions());

        Saving.Exploring stopping = new Saving.Exploring(true, nov3, false, 8, 2, 120, new Saving.Now(Saving.Doing.STOPPING, nov3, null));
        TaskLine halting = Present.of(TaskLines.exploring(List.of("!c"), "!c", chat("Familia"), stopping, java.time.ZoneOffset.UTC));
        assertEquals(new TaskAction("stop:!c", "Deteniendo…", "Detener la búsqueda en Familia", false), halting.actions().getFirst());
        assertEquals(TaskLines.UNKNOWN, Present.of(halting.done()), "moving with no count");
        assertNull(TaskLines.exploring(List.of(), "!c", null, stopping, java.time.ZoneOffset.UTC));
    }

    @Test
    void wakingTheArchiveSaysNOfM() {
        TaskLine chats = TaskLines.waking(new Waking(Step.CHATS, 200, 3699), false);
        assertEquals("Reactivando lo archivado de Discord: recibiendo todo de nuevo…", chats.what());
        assertEquals("Chats poniéndose al día", chats.stage());
        assertEquals("200 de 3699", chats.count());
        assertEquals(200.0 / 3699, Present.of(chats.done()), 1e-9);
        assertTrue(chats.a11y().contains("Reactivando") && chats.a11y().contains("200 de 3699"), chats.a11y());

        TaskLine server = TaskLines.waking(new Waking(Step.SERVER, 0, 0, "Furry Moonfest"), false);
        assertEquals("Reactivando Furry Moonfest: recibiendo todo de nuevo…", server.what());
        assertEquals("", server.count(), "no count for a server");
        assertEquals(TaskLines.UNKNOWN, Present.of(server.done()));
        assertEquals("No se pudo terminar de ponerse al día: se intentará de nuevo en breve",
                TaskLines.waking(new Waking(Step.RETRYING, 100, 3699), false).what());

        TaskLine upToDate = TaskLines.waking(new Waking(Step.DONE, 3699, 3699), true);
        assertEquals("Al día", upToDate.what());
        assertEquals(1.0, Present.of(upToDate.done()), 1e-9);
        assertEquals("Al día", upToDate.a11y());
    }

    @Test
    void protectionSaysItsStage() {
        long now = 1_000_000;
        Protection going = new Protection(Protection.Phase.PROTECTING, "IMG_1.jpg", ProtectionLevel.MEDIUM, null, 0.25, now - 60_000, null);
        TaskLine line = Present.of(TaskLines.protection(going, now));
        assertEquals(I18n.t("cloak.bar.protecting", "IMG_1.jpg", I18n.t("cloak.level.MEDIUM")), line.what());
        assertEquals(I18n.t("cloak.bar.working"), line.stage());
        assertEquals("25 %", line.count());
        assertEquals("faltan ~3 min", line.countDetail(), "three more minutes at the pace so far");
        assertEquals(List.of("cancel"), line.actions().stream().map(TaskAction::id).toList());

        Protection installing = new Protection(Protection.Phase.INSTALLING, "IMG_1.jpg", ProtectionLevel.MEDIUM, "cloak.step.download", -1, 0, null);
        TaskLine install = Present.of(TaskLines.protection(installing, now));
        assertEquals(I18n.t("cloak.step.download"), install.stage());
        assertEquals(TaskLines.UNKNOWN, Present.of(install.done()));
        assertEquals("", install.count());

        Protection failed = new Protection(Protection.Phase.FAILED, "IMG_1.jpg", ProtectionLevel.STRONG, null, 0.5, now, "sin memoria");
        TaskLine fail = Present.of(TaskLines.protection(failed, now));
        assertEquals(I18n.t("cloak.bar.failed", "IMG_1.jpg", I18n.t("cloak.level.STRONG")), fail.what());
        assertEquals("sin memoria", fail.stage());
        assertNull(fail.done(), "no bar for a failure");
        assertEquals(List.of("close"), fail.actions().stream().map(TaskAction::id).toList());
        for (Protection.Phase p : List.of(Protection.Phase.IDLE, Protection.Phase.DONE, Protection.Phase.CANCELLED)) {
            assertNull(TaskLines.protection(new Protection(p, null, null, null, 0, 0, null), now), p.name());
        }
    }

    @Test
    void olderChatsSayEachNetworksAnswer() {
        TaskLine running = TaskLines.olderChats(new Loading(Network.TELEGRAM, Stage.ARRIVING, 37, 1, 3, Map.of()), false);
        assertEquals(I18n.t("olderChats.bar.loading", "Telegram"), running.what());
        assertEquals("Llegando chats: 37 nuevos", running.stage());
        assertEquals(I18n.t("olderChats.bar.count", 2, 3), running.count(), "the second of three networks");
        assertEquals(I18n.t("olderChats.bar.networks"), running.countDetail());
        for (String part : List.of(running.what(), running.stage(), running.count())) assertTrue(running.a11y().contains(part), running.a11y());
        assertEquals(I18n.t("olderChats.bar.restarting"), TaskLines.olderChats(new Loading(Network.TELEGRAM, Stage.RESTARTING, 0, 0, 1, Map.of()), false).stage());
        assertEquals(I18n.t("olderChats.bar.asking"), TaskLines.olderChats(new Loading(Network.TELEGRAM, Stage.ASKING, 0, 0, 1, Map.of()), false).stage());

        Map<Network, Answer> answers = new LinkedHashMap<>();
        answers.put(Network.TELEGRAM, new Answer.Loaded(30));
        answers.put(Network.DISCORD, new Answer.Loaded(7));
        answers.put(Network.WHATSAPP, new Answer.NothingMore());
        answers.put(Network.INSTAGRAM, new Answer.NotPossible("sin cuenta"));
        TaskLine done = TaskLines.olderChats(new Loading(Network.INSTAGRAM, Stage.DONE, 0, 4, 4, answers), true);
        assertEquals("37 chats nuevos: Telegram 30, Discord 7. WhatsApp: nada más. Instagram: no es posible, sin cuenta.", done.what());
        assertEquals(I18n.t("olderChats.bar.noneNew"), TaskLines.result(Map.of(Network.TELEGRAM, new Answer.NothingMore())).split(" Telegram")[0]);
    }

    /** The day said is the core's clock's, never the computer's own zone: two hours past midnight in UTC is still the 2nd in Bogotá. */
    @Test
    void theDayIsTheCoresZones() {
        Instant early = Instant.parse("2026-11-03T02:00:00Z");
        Saving.Exploring e = new Saving.Exploring(true, early, false, 0, 0, 0, new Saving.Now(Saving.Doing.LOOKING, early, null));
        assertTrue(TaskLines.pastState(e, java.time.ZoneOffset.UTC).contains("3 nov 2026"), "UTC");
        assertTrue(TaskLines.pastState(e, java.time.ZoneId.of("America/Bogota")).contains("2 nov 2026"), "Bogotá");
    }
}
