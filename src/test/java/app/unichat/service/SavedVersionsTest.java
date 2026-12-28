package app.unichat.service;

import app.unichat.model.SavedText;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A message's kept versions as the core says them: what each is, when (in the core's zone) and who. */
class SavedVersionsTest {
    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");
    private static final Instant SENT = Instant.parse("2026-10-26T15:04:05Z");

    private static SavedText version(Instant seen, String text, boolean written) {
        return new SavedText("$1", "!c", SENT, seen, "Ana", "@ana", false, text, written);
    }

    private static String when(Instant at) {
        return app.unichat.support.Formats.dateTime(at, BOGOTA);
    }

    @Test
    void eachVersionSaysWhatItIsWhenInTheZoneGivenAndWho() {
        Instant edit = SENT.plusSeconds(3600);
        List<Saving.Version> v = SavedVersions.of(List.of(version(SENT, "hola", false), version(edit, "hola!", false)), BOGOTA);
        assertEquals(new Saving.Version(I18n.t("savedText.version", when(SENT), "Ana"), "hola"), v.get(0));
        assertEquals(new Saving.Version(I18n.t("savedText.marked", when(edit), "Ana", I18n.t("autosave.texts.EDITED")), "hola!"), v.get(1),
                "an edit is said when it was seen");
        org.junit.jupiter.api.Assertions.assertTrue(v.get(0).meta().contains("10:04"), "Bogotá's hour, not UTC's: " + v.get(0).meta());
    }

    @Test
    void whatWasWrittenBeforeTheAiIsSaidAsSent() {
        Instant later = SENT.plusSeconds(60);
        List<Saving.Version> v = SavedVersions.of(List.of(version(later, "hla", true), version(later, "hola", false)), BOGOTA);
        assertEquals(I18n.t("savedText.marked", when(SENT), "Ana", I18n.t("autosave.texts.WRITTEN")), v.get(0).meta());
        assertEquals(I18n.t("savedText.marked", when(later), "Ana", I18n.t("autosave.texts.CORRECTED")), v.get(1).meta());
    }

    @Test
    void theRoleGivesTheVersionsOfWhatItKept() throws Exception {
        Saving kept = new Saving() {
            @Override public java.nio.file.Path folder(app.unichat.model.Chat chat) { return NONE.folder(chat); }
            @Override public java.nio.file.Path baseFolder() { return NONE.baseFolder(); }
            @Override public boolean baseChosen() { return false; }
            @Override public boolean hasOwnFolder(String chatId) { return false; }
            @Override public java.util.concurrent.CompletableFuture<Integer> setBase(java.nio.file.@org.jspecify.annotations.Nullable Path folder) { return NONE.setBase(folder); }
            @Override public java.util.concurrent.CompletableFuture<Integer> setOwn(app.unichat.model.Chat chat, java.nio.file.@org.jspecify.annotations.Nullable Path folder) { return NONE.setOwn(chat, folder); }
            @Override public java.util.concurrent.CompletableFuture<Boolean> saveLink(app.unichat.model.Message m, String url) { return NONE.saveLink(m, url); }
            @Override public void startNow(String chatId) { /* not asked here */ }
            @Override public java.util.concurrent.CompletableFuture<List<SavedText>> said(app.unichat.model.Message m) {
                return java.util.concurrent.CompletableFuture.completedFuture(List.of(version(SENT, "hola", false)));
            }
            @Override public java.util.concurrent.CompletableFuture<List<app.unichat.model.KeptLine>> olderThan(app.unichat.model.Chat chat, Instant before) { return NONE.olderThan(chat, before); }
            @Override public void wroteBefore(String chatId, String sent, String written) { /* not asked here */ }
            @Override public void addArrivalListener(Runnable r) { /* not asked here */ }
            @Override public void removeArrivalListener(Runnable r) { /* not asked here */ }
            @Override public Exploring exploring(String chatId) { return NONE.exploring(chatId); }
            @Override public List<String> exploringChats() { return List.of(); }
            @Override public void addExploringListener(Runnable r) { /* not asked here */ }
            @Override public void removeExploringListener(Runnable r) { /* not asked here */ }
            @Override public void explore(String chatId) { /* not asked here */ }
            @Override public void stopExploring(String chatId) { /* not asked here */ }
        };
        List<Saving.Version> v = kept.versions(new app.unichat.model.Message("$1", "!c", "@ana", "Ana", false, SENT)).get();
        assertEquals("hola", v.get(0).text());
        assertEquals(SavedVersions.of(List.of(version(SENT, "hola", false)), WindowViews.CLOCK.getZone()), v, "in the core's zone");
    }
}
