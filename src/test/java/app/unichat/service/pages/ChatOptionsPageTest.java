package app.unichat.service.pages;

import app.unichat.api.SettingsPages;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.SaveKind;
import app.unichat.service.MockChatService;
import app.unichat.service.Saving;
import app.unichat.service.Savings;
import app.unichat.support.I18n;
import app.unichat.support.Opening;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chat's options, as the core draws them for any window: every rule of the sheet is here, none in a window. */
class ChatOptionsPageTest {
    private static final String FAMILY = "!family:demo";
    private static final String MOM = "!mom:demo";

    private final Function<app.unichat.service.ChatService, Saving> savingBefore = Savings.current();
    private final Opening.Opener openerBefore = Opening.opener();
    private final MockChatService svc = new MockChatService();
    private final ChatOptionsPage page = new ChatOptionsPage();

    @AfterEach
    void back() throws Exception {
        Savings.use(savingBefore);
        Opening.openWith(openerBefore);
        for (String id : List.of(FAMILY, MOM)) {
            svc.setAutoSave(id, false, Set.of()).get();
            svc.setAutoSave(id, true, Set.of()).get();
            svc.setMediaHidden(id, false).get();
        }
        svc.stop();
    }

    /** A window with {@code chatId} open and its options over it. */
    private Context open(String chatId) {
        Context c = Contexts.of(svc, null, () -> { });
        c.place().open(chatId);
        c.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, null, SettingsPages.CHAT));
        return c;
    }

    private Drawn draw(Context c) { return page.draw(c); }

    private static @Nullable Item find(Drawn d, String id) { return d.has(id) ? d.item(id) : null; }

    @Test
    void theMineOffNoteShowsOnlyWhileWhatOthersSendIsSavedAndMineIsnt() throws Exception {
        nothingSaved(FAMILY);
        Context c = open(FAMILY);
        assertNull(find(draw(c), ChatOptionsPage.MINE_OFF), "nothing saved: nothing to say");
        draw(c).set(ChatOptionsPage.THEIRS, "true");
        Item note = draw(c).item(ChatOptionsPage.MINE_OFF);
        assertEquals(I18n.t("chatOptions.autoSaveMineOff"), note.label());
        assertEquals(Tone.WARNING, note.tone());
        draw(c).set(ChatOptionsPage.MINE, "true");
        assertNull(find(draw(c), ChatOptionsPage.MINE_OFF), "mine saved too");
    }

    @Test
    void theKindsAreEverySaveKindOffWhileTheSwitchIsAndTurningOnTicksThemAll() throws Exception {
        nothingSaved(FAMILY);
        Context c = open(FAMILY);
        Drawn d = draw(c);
        for (SaveKind k : SaveKind.values()) {
            Item kind = d.item(ChatOptionsPage.THEIRS + "." + k.name());
            assertFalse(kind.enabled(), "waits for the switch: " + k);
            assertEquals("true", kind.value(), "none chosen shows them all: " + k);
            assertEquals(I18n.t("chatOptions.autoSave") + ": " + I18n.t("chatOptions.kind." + k.name()), kind.a11y());
        }
        d.set(ChatOptionsPage.THEIRS, "true");
        assertEquals(EnumSet.allOf(SaveKind.class), svc.autoSaves(FAMILY, false), "on: everything");
        draw(c).set(ChatOptionsPage.THEIRS + ".GIFS", "false");
        assertEquals(EnumSet.complementOf(EnumSet.of(SaveKind.GIFS)), svc.autoSaves(FAMILY, false), "GIFs left out");
        assertTrue(svc.autoSaves(FAMILY, true).isEmpty(), "what I send untouched");
        assertEquals("false", draw(c).item(ChatOptionsPage.THEIRS + ".GIFS").value());
        draw(c).set(ChatOptionsPage.THEIRS, "false");
        assertTrue(svc.autoSaves(FAMILY, false).isEmpty(), "off");
    }

    /** The texts turned off on both sides, as the person does: nothing saved in {@code chatId}. */
    private void nothingSaved(String chatId) throws InterruptedException, java.util.concurrent.ExecutionException {
        svc.setAutoSave(chatId, false, Set.of()).get();
        svc.setAutoSave(chatId, true, Set.of()).get();
    }

    @Test
    void theTextsAreTickedByDefaultOnBothSidesAndNothingElse() {
        Drawn d = draw(open(FAMILY));
        for (String side : List.of(ChatOptionsPage.THEIRS, ChatOptionsPage.MINE)) {
            assertEquals("true", d.item(side).value(), "something is saved: " + side);
            Item texts = d.item(side + "." + SaveKind.TEXTS.name());
            assertEquals("true", texts.value(), "the texts ticked: " + side);
            assertTrue(texts.enabled(), "and can be unticked: " + side);
            for (SaveKind k : EnumSet.complementOf(EnumSet.of(SaveKind.TEXTS))) {
                assertEquals("false", d.item(side + "." + k.name()).value(), "off until chosen: " + side + " " + k);
            }
        }
        assertNull(find(d, ChatOptionsPage.MINE_OFF), "both sides keep their texts: nothing to warn of");
    }

    @Test
    void aBridgesBotChatOffersNoTextsAndKeepsNone() {
        app.unichat.Present.of(svc.chat(FAMILY)).setBridgeBot(true); // its sign-ins' secrets go there as my messages
        Drawn d = draw(open(FAMILY));
        for (String side : List.of(ChatOptionsPage.THEIRS, ChatOptionsPage.MINE)) {
            assertFalse(d.has(side + "." + SaveKind.TEXTS.name()), "no texts to tick: " + side);
            assertEquals("false", d.item(side).value(), "nothing saved by default: " + side);
        }
        d.set(ChatOptionsPage.MINE, "true");
        assertEquals(EnumSet.complementOf(EnumSet.of(SaveKind.TEXTS)), svc.autoSaves(FAMILY, true), "on: every kind it offers");
        assertFalse(svc.textsChosen(FAMILY), "the texts never chosen there");
    }

    @Test
    void untickingTheTextsIsStoredAsAnExplicitOff() {
        Context c = open(FAMILY);
        draw(c).set(ChatOptionsPage.THEIRS + "." + SaveKind.TEXTS.name(), "false");
        assertTrue(svc.autoSaves(FAMILY, false).isEmpty(), "off");
        assertEquals(EnumSet.of(SaveKind.TEXTS), svc.autoSaves(FAMILY, true), "the other side as it was");
        Drawn d = draw(c);
        assertEquals("false", d.item(ChatOptionsPage.THEIRS).value(), "nothing saved of theirs now");
        String file = new String(svc.preferencesJson(), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(file.contains("\"autoSaveTexts\":false"), "a choice in the file, which travels: " + file);
    }

    /** The chats {@code startNow} was asked for, in order. */
    private List<String> startsHeard() {
        List<String> started = new ArrayList<>();
        Savings.use(s -> (Saving) Proxy.newProxyInstance(Saving.class.getClassLoader(), new Class<?>[]{Saving.class}, (p, m, args) -> { // NOPMD: UseProperClassLoader, the proxy lives where its interface does
            if (m.getName().equals("startNow")) {
                started.add((String) args[0]);
                return null;
            }
            try {
                return m.invoke(Saving.NONE, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getCause();
            }
        }));
        return started;
    }

    @Test
    void filesChosenOnOneSideWhileTheOtherSavesThemKeepWhereSavingGot() throws Exception {
        List<String> started = startsHeard();
        svc.setAutoSave(FAMILY, false, EnumSet.of(SaveKind.PHOTOS)).get(); // theirs saving photos, one maybe held by a failure
        Context c = open(FAMILY);
        draw(c).set(ChatOptionsPage.MINE + "." + SaveKind.PHOTOS.name(), "true");
        draw(c).set(ChatOptionsPage.MINE, "false");
        draw(c).set(ChatOptionsPage.MINE, "true");
        assertEquals(List.of(), started, "the chat's mark stays: moved, it let a held message go unsaved");
    }

    @Test
    void theMineOffNoteIsAboutFilesNotTheDefaultTexts() throws Exception {
        Context c = open(FAMILY);
        draw(c).set(ChatOptionsPage.THEIRS + "." + SaveKind.PHOTOS.name(), "true");
        assertEquals(I18n.t("chatOptions.autoSaveMineOff"), draw(c).item(ChatOptionsPage.MINE_OFF).label(),
                "their photos saved, mine not: said, though my texts are kept");
        draw(c).set(ChatOptionsPage.THEIRS + "." + SaveKind.PHOTOS.name(), "false");
        draw(c).set(ChatOptionsPage.MINE + "." + SaveKind.TEXTS.name(), "false");
        assertNull(find(draw(c), ChatOptionsPage.MINE_OFF), "no files saved of theirs: nothing to compare");
    }

    @Test
    void aKindTickedBesideTheDefaultTextsSavesFromNowOn() throws Exception {
        List<String> started = startsHeard();
        Context c = open(FAMILY);
        draw(c).set(ChatOptionsPage.THEIRS + "." + SaveKind.PHOTOS.name(), "true");
        assertEquals(EnumSet.of(SaveKind.PHOTOS, SaveKind.TEXTS), svc.autoSaves(FAMILY, false));
        assertEquals(List.of(FAMILY), started, "the first files chosen start now, as the switch does: never the history");
        draw(c).set(ChatOptionsPage.THEIRS + "." + SaveKind.VIDEOS.name(), "true");
        assertEquals(List.of(FAMILY), started, "files were saved already: nothing starts again");
    }

    @Test
    void theProfilesMediaIsShownUnlessHidden() {
        Context c = open(FAMILY);
        assertEquals("true", draw(c).item(ChatOptionsPage.SHOW_MEDIA).value());
        draw(c).set(ChatOptionsPage.SHOW_MEDIA, "false");
        assertTrue(svc.mediaHidden(FAMILY));
    }

    @Test
    void thePastWorksOnlyWhileSomethingIsSavedAndItsButtonSaysWhereItIs() throws Exception {
        Explorer ex = new Explorer();
        Savings.use(s -> ex.saving());
        nothingSaved(FAMILY);
        Context c = open(FAMILY);
        Item go = draw(c).item(ChatOptionsPage.PAST);
        assertFalse(go.enabled(), "nothing saved: nothing to look for");
        assertEquals(I18n.t("chatOptions.pastStart"), go.label());
        svc.setAutoSave(FAMILY, true, Set.of(SaveKind.PHOTOS)).get();
        assertTrue(draw(c).item(ChatOptionsPage.PAST).enabled(), "what I send saved is enough");
        draw(c).press(ChatOptionsPage.PAST, "").get();
        assertEquals(List.of("explore"), ex.calls);
        ex.now = new Saving.Exploring(true, null, false, 0, 0, 0, null);
        assertEquals(I18n.t("chatOptions.pastStop"), draw(c).item(ChatOptionsPage.PAST).label());
        assertTrue(draw(c).has(ChatOptionsPage.PAST_WORKING), "running: the bar");
        draw(c).press(ChatOptionsPage.PAST, "").get();
        assertEquals(List.of("explore", "stop"), ex.calls);
        ex.now = new Saving.Exploring(true, null, false, 0, 0, 0, new Saving.Now(Saving.Doing.STOPPING, null, null));
        Item stopping = draw(c).item(ChatOptionsPage.PAST);
        assertEquals(I18n.t("chatOptions.pastStopping"), stopping.label());
        assertFalse(stopping.enabled(), "stopping: nothing to press");
        ex.now = new Saving.Exploring(false, null, true, 0, 0, 0, null);
        assertEquals(I18n.t("chatOptions.pastAgain"), draw(c).item(ChatOptionsPage.PAST).label(), "been to the start");
        assertFalse(draw(c).has(ChatOptionsPage.PAST_WORKING));
        assertEquals(1, ex.listeners.size(), "heard once while shown");
        page.left(c.window());
        assertTrue(ex.listeners.isEmpty(), "and no more once left");
    }

    @Test
    void openingTheFolderIsTheCoresAndMakesItFirst() throws Exception {
        CountDownLatch opened = new CountDownLatch(1);
        List<Path> paths = new ArrayList<>();
        Opening.openWith(p -> {
            paths.add(p);
            opened.countDown();
        });
        Context c = open(FAMILY);
        draw(c).press(ChatOptionsPage.OPEN_FOLDER, "").get();
        opened.await();
        Path folder = Savings.of(svc).folder(app.unichat.Present.of(svc.chat(FAMILY)));
        assertEquals(List.of(folder), paths);
        assertTrue(java.nio.file.Files.isDirectory(folder), "made, to look at it empty");
        assertEquals(I18n.t("chatOptions.folderTitle"), draw(c).item(ChatOptionsPage.FOLDER).label());
        assertFalse(draw(c).has(ChatOptionsPage.GENERAL_FOLDER), "the general one already");
    }

    @Test
    void leavingIsOnItsOwnTabWordedForAGroupOrADirectChat() throws Exception {
        Context group = open(FAMILY);
        assertFalse(draw(group).has(ChatOptionsPage.LEAVE), "not among the everyday options");
        draw(group).set(ChatOptionsPage.TAB, ChatOptionsPage.DANGER);
        Drawn d = draw(group);
        assertFalse(d.has(ChatOptionsPage.SHOW_MEDIA), "the general options aren't there");
        assertEquals(I18n.t("info.leaveGroup"), d.item(ChatOptionsPage.LEAVE).label());
        Context direct = open(MOM);
        draw(direct).set(ChatOptionsPage.TAB, ChatOptionsPage.DANGER);
        assertEquals(I18n.t("info.deleteChat"), draw(direct).item(ChatOptionsPage.LEAVE).label());
        draw(direct).press(ChatOptionsPage.LEAVE, "").get();
        assertEquals(I18n.t("chatOptions.leaveYesChat"), draw(direct).item(ChatOptionsPage.LEAVE_YES).label(),
                "a whole sentence of its own, in every language");
    }

    @Test
    void leavingAsksFirstTheSafeAnswerInItsPlaceAndYesClosesTheSheetAndLeaves() throws Exception {
        Context c = open(FAMILY);
        draw(c).set(ChatOptionsPage.TAB, ChatOptionsPage.DANGER);
        draw(c).press(ChatOptionsPage.LEAVE, "").get();
        Drawn asked = draw(c);
        assertEquals(I18n.t("folders.dialog.cancel"), asked.item(ChatOptionsPage.LEAVE).label(), "the keyboard stays on the safe answer");
        assertEquals(I18n.t("chatOptions.leaveYesGroup"), asked.item(ChatOptionsPage.LEAVE_YES).label());
        assertEquals(Tone.DANGER, asked.item(ChatOptionsPage.LEAVE_YES).tone());
        asked.press(ChatOptionsPage.LEAVE, "").get();
        assertFalse(draw(c).has(ChatOptionsPage.LEAVE_YES), "cancelled: asked again from the start");
        org.junit.jupiter.api.Assertions.assertNotNull(svc.chat(FAMILY), "not left");
        draw(c).press(ChatOptionsPage.LEAVE, "").get();
        draw(c).press(ChatOptionsPage.LEAVE_YES, "").get();
        assertNull(svc.chat(FAMILY), "left");
        assertEquals(Sheet.NONE, c.place().place().sheet(), "the core closed the sheet");
        assertEquals(List.of(I18n.t("info.left", I18n.t("demo.title.family"))), Contexts.TOASTS);
    }

    @Test
    void aWindowLeavingThePageStartsAgainOnItsGeneralTab() {
        Context c = open(FAMILY);
        draw(c).set(ChatOptionsPage.TAB, ChatOptionsPage.DANGER);
        page.left(c.window());
        assertEquals(ChatOptionsPage.GENERAL, draw(c).item(ChatOptionsPage.TAB).value());
    }

    /** Another chat opened under the sheet starts on its own General tab: the "leave?" asked of the first is gone with it. */
    @Test
    void anotherChatOpenedUnderTheSheetAsksNothingAndAStaleYesIsRefused() throws Exception {
        Context c = open(FAMILY);
        draw(c).set(ChatOptionsPage.TAB, ChatOptionsPage.DANGER);
        draw(c).press(ChatOptionsPage.LEAVE, "").get();
        Drawn asked = draw(c);
        c.place().open(MOM);
        assertEquals(ChatOptionsPage.GENERAL, draw(c).item(ChatOptionsPage.TAB).value(), "the other chat's own tab");
        assertThrows(IllegalStateException.class, () -> draw(c).press(ChatOptionsPage.LEAVE_YES, "").get(), "no yes is offered now");
        assertTrue(asked.has(ChatOptionsPage.LEAVE_YES), "only a page drawn before had it");
        assertTrue(svc.chat(FAMILY) != null && svc.chat(MOM) != null, "nobody left");
    }

    /** The sheet is gone by then: a leave that fails is said as a toast, worded for a group or a chat. */
    @Test
    void aLeaveThatFailsIsSaid() throws Exception {
        MockChatService failing = new MockChatService() {
            @Override public CompletableFuture<Void> leaveChat(String chatId) {
                return CompletableFuture.failedFuture(new IllegalStateException("offline"));
            }
        };
        try {
            Context c = Contexts.of(failing, null, () -> { });
            c.place().open(FAMILY);
            c.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, null, SettingsPages.CHAT));
            page.draw(c).set(ChatOptionsPage.TAB, ChatOptionsPage.DANGER);
            page.draw(c).press(ChatOptionsPage.LEAVE, "").get();
            page.draw(c).press(ChatOptionsPage.LEAVE_YES, "").get();
            assertEquals(List.of(I18n.t("chatOptions.leaveFailedGroup", I18n.t("demo.title.family"), "offline")), Contexts.TOASTS);
            org.junit.jupiter.api.Assertions.assertNotNull(failing.chat(FAMILY), "still there");
        } finally {
            failing.stop();
        }
    }

    @Test
    void aFolderThatWontOpenIsSaid() throws Exception {
        CountDownLatch tried = new CountDownLatch(1);
        Opening.openWith(p -> {
            tried.countDown();
            throw new java.io.IOException("no file manager");
        });
        Context c = open(FAMILY);
        draw(c).press(ChatOptionsPage.OPEN_FOLDER, "").get();
        tried.await();
        java.awt.EventQueue.invokeAndWait(() -> { }); // the failure is said on the opener's thread, after it
        assertEquals(List.of(I18n.t("chatOptions.openFolderFailed")), Contexts.TOASTS);
    }

    /** Its own folder: chosen with the core's picker (a window that has none), then back under the general one. */
    @Test
    void theChatsOwnFolderIsChosenAndGoesBackUnderTheGeneralOne() throws Exception {
        Folders own = new Folders();
        Savings.use(s -> own.saving());
        Context c = open(FAMILY);
        draw(c).press(ChatOptionsPage.FOLDER, Form.BROWSE).get();
        Drawn picker = app.unichat.Present.of(c.steps().step(ChatOptionsPage.ID)).draw(c); // as a window's settings draw a step
        assertEquals(I18n.t("folder.title"), picker.page().title(), "the core's picker, a step of the page");
        picker.press("folder.choose", "").get();
        String home = Path.of(System.getProperty("user.home")).toRealPath().toString(); // where the picker starts: the general folder's
        assertEquals(List.of("own " + home), own.calls);
        own.hasOwn = true;
        assertNull(c.steps().step(ChatOptionsPage.ID), "the page again");
        Drawn back = draw(c);
        back.press(ChatOptionsPage.GENERAL_FOLDER, "").get();
        assertEquals(List.of("own " + home, "own general"), own.calls);
    }

    /** A draw that comes after the sheet went hears nothing: else the past's run would tell a window that left, for good. */
    @Test
    void aDrawAfterTheSheetWentHearsNothing() {
        Explorer ex = new Explorer();
        Savings.use(s -> ex.saving());
        Context c = open(FAMILY);
        c.place().closeSheet();
        draw(c);
        assertTrue(ex.listeners.isEmpty());
    }

    /** A saving whose chat folders are the test's. */
    private static final class Folders {
        volatile boolean hasOwn;
        final List<String> calls = new java.util.concurrent.CopyOnWriteArrayList<>();

        Saving saving() {
            return (Saving) Proxy.newProxyInstance(Saving.class.getClassLoader(), new Class<?>[]{Saving.class}, (p, m, args) -> { // NOPMD: UseProperClassLoader, the proxy lives where its interface does
                switch (m.getName()) {
                    case "hasOwnFolder" -> {
                        return hasOwn;
                    }
                    case "setOwn" -> {
                        calls.add("own " + (args[1] == null ? "general" : args[1]));
                        return CompletableFuture.completedFuture(0);
                    }
                    default -> {
                        try {
                            return m.invoke(Saving.NONE, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }
                }
            });
        }
    }

    /** A saving whose going through the past is the test's. */
    private static final class Explorer {
        volatile Saving.Exploring now = new Saving.Exploring(false, null, false, 0, 0, 0, null);
        final List<String> calls = new ArrayList<>();
        final List<Runnable> listeners = new ArrayList<>();

        Saving saving() {
            return (Saving) Proxy.newProxyInstance(Saving.class.getClassLoader(), new Class<?>[]{Saving.class}, (p, m, args) -> { // NOPMD: UseProperClassLoader, the proxy lives where its interface does
                switch (m.getName()) {
                    case "exploring" -> {
                        return now;
                    }
                    case "explore" -> calls.add("explore");
                    case "stopExploring" -> calls.add("stop");
                    case "addExploringListener" -> listeners.add((Runnable) args[0]);
                    case "removeExploringListener" -> listeners.remove((Runnable) args[0]);
                    default -> {
                        try {
                            return m.invoke(Saving.NONE, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }
                }
                return null;
            });
        }
    }
}
