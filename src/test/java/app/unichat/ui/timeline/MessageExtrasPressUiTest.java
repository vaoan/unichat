package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.api.Transcript;
import app.unichat.api.Transcription;
import app.unichat.autosave.AutoSave;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.model.SaveKind;
import app.unichat.service.OlderChats;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The items a message's menu has only for some messages, each chosen with the pointer: a voice note's transcript, a deleted
 * one's kept text, a sticker's, a link to save, the AI's; the keys that go with them; and the command bar's older chats.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MessageExtrasPressUiTest {
    private static final String ANDRES = "!andres:demo";
    private static final String NOTE = "demo://voice-note.ogg";

    /** The demo, with older chats to load on Telegram, as the core would offer them. */
    static final class Demo extends ScriptedChatService implements OlderChats {
        @Override public List<Plan> plans(Collection<Network> inView) {
            return inView.contains(Network.TELEGRAM) ? List.of(new Plan(Network.TELEGRAM, 100, true, false, false, null)) : List.of();
        }

        @Override public boolean hasMore(Collection<Network> inView) { return !plans(inView).isEmpty(); }

        @Override public @Nullable Loading loading() { return null; }

        @Override public void addLoadingListener(Runnable l) { /* nothing loads in this fake */ }

        @Override public void removeLoadingListener(Runnable l) { /* nothing loads in this fake */ }
    }

    /** Transcripts the test decides, telling the window as the core would. */
    private static final class Transcripts implements Transcription {
        final Map<String, Transcript> states = new ConcurrentHashMap<>();
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final List<String> requested = new CopyOnWriteArrayList<>();

        @Override public @Nullable Transcript state(@Nullable String mediaUrl) { return mediaUrl == null ? null : states.get(mediaUrl); }
        @Override public void addListener(Runnable l) { listeners.add(l); }
        @Override public void removeListener(Runnable l) { listeners.remove(l); }
        @Override public void request(String mediaUrl) { requested.add(mediaUrl); }
        @Override public void requestAhead(String mediaUrl) { /* nothing to fetch ahead */ }
        @Override public @Nullable String await(String mediaUrl, java.time.Duration timeout) { return null; }
    }

    private final Demo svc = new Demo();
    private final WindowSlot window = new WindowSlot();
    private final Transcription transcription = Core.transcription();
    private final app.unichat.api.Assistant assistant = Core.assistant();

    @AfterEach
    void close() throws Exception {
        try {
            window.close();
        } finally {
            Core.use(transcription);
            Core.use(assistant);
            AiButtons.show(false);
            java.nio.file.Files.deleteIfExists(app.unichat.settings.Settings.dataDir().resolve("media-library.json"));
            app.unichat.service.picks.Libraries.forget();
        }
    }

    @Test
    @Covers({"act:TRANSCRIBE", "key:TRANSCRIBE", "act:COPY_TRANSCRIPT", "key:PLAY"})
    void aVoiceNoteIsTranscribedPlayedAndItsTranscriptCopied() throws Exception {
        Transcripts fake = new Transcripts();
        Core.use(fake);
        PersonWindow w = window.open(svc, PersonWindow.FAMILY);
        Message note = Rows.newest(w, PersonWindow.FAMILY, m -> m.type() == MessageType.AUDIO);
        Rows.choose(w, note, I18n.t("message.transcribe"));
        assertEquals(List.of(NOTE), fake.requested, "its menu asks the core");

        w.person.press(Rows.bubble(w, note)); // picked, the messages have the keyboard
        w.person.keys(KeyCode.T);
        assertEquals(List.of(NOTE, NOTE), fake.requested, "T asks too");

        w.person.keys(KeyCode.P);
        FxWait.until("P plays it: the audio bar", () -> w.view.lookup(".audio-bar") != null && w.view.lookup(".audio-bar").isVisible());
        w.person.keys(KeyCode.P); // and pauses it

        FxWait.onFx(() -> {
            fake.states.put(NOTE, new Transcript.Done("hola, ya llegué"));
            fake.listeners.forEach(Runnable::run);
        });
        // Its row is drawn again with the transcript under it: the menu is asked for on that drawing, not the one before.
        FxWait.until("the transcript shows under it", () -> {
            javafx.scene.control.ListCell<?> c = Rows.cell(w, note);
            return c != null && c.lookupAll("*").stream().anyMatch(n -> (n instanceof javafx.scene.text.Text t && "hola, ya llegué".equals(t.getText()))
                    || (n instanceof javafx.scene.control.Labeled l && "hola, ya llegué".equals(l.getText())));
        });
        Rows.choose(w, note, I18n.t("message.copyTranscript"));
        assertEquals("hola, ya llegué", Rows.clipboard());
    }

    @Test
    @Covers({"act:SAVED_TEXT", "timeline/SavedTextSheet.java:versions.common.copy", "timeline/SavedTextSheet.java:show.info.close"})
    void aDeletedMessagesKeptTextIsShownCopiedAndClosed() throws Exception {
        AutoSave.of(svc);
        svc.setAutoSave(ANDRES, EnumSet.of(SaveKind.TEXTS)).get();
        PersonWindow w = window.open(svc, ANDRES);
        svc.receive(ANDRES, "mañana no puedo ir");
        Message said = Rows.newest(w, ANDRES, m -> m.body().equals("mañana no puedo ir"));
        Rows.show(w, said);
        svc.rewrite(ANDRES, said.id(), (java.util.function.Consumer<Message>) Message::markDeleted);
        FxWait.until("shown as deleted", () -> {
            javafx.scene.control.ListCell<?> c = Rows.cell(w, said);
            return c != null && c.lookup(".deleted-text") != null;
        });
        Rows.choose(w, said, I18n.t("message.savedText"));
        Node sheet = w.find(".saved-text-sheet");
        Node copy = w.find("the version's copy", n -> n instanceof javafx.scene.control.Button b && I18n.t("common.copy").equals(b.getText()));
        Person.reachable(copy);
        w.person.press(copy);
        assertEquals("mañana no puedo ir", Rows.clipboard());
        Node close = FxWait.fx(() -> Present.of(sheet.lookup(".primary-button")));
        Person.reachable(close);
        w.person.press(close);
        FxWait.until("the sheet goes", () -> w.view.lookup(".saved-text-sheet") == null);
    }

    @Test
    @Covers({"act:ENLARGE", "act:FAVORITE", "act:SHOW_SET"})
    void aStickerIsEnlargedFavouredAndItsSetShown() throws Exception {
        var info = new ObjectMapper().readTree("""
                {"mimetype":"image/webp","fi.mau.bridged_sticker":{"network":"telegram","id":"7","pack_url":"https://t.me/addstickers/gatitos"}}""");
        svc.sendSticker(PersonWindow.FAMILY, new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://demo/s1", "image/webp", 64, 64, info), null).get();
        PersonWindow w = window.open(svc, PersonWindow.FAMILY);
        Message sticker = Rows.newest(w, PersonWindow.FAMILY, m -> m.type() == MessageType.STICKER);

        // Not Rows.choose: what it opens is a window of its own, so the window isn't back as it was once the menu closes.
        Person.Opened enlarge = Rows.menu(w, sticker);
        enlarge.choose(I18n.t("library.enlarge"));
        FxWait.until("the menu closes", () -> !enlarge.popup.isShowing());
        FxWait.until("its viewer", () -> stickerViewer() != null);
        FxWait.onFx(() -> Present.of(stickerViewer()).close());
        FxWait.until("the viewer closes", () -> stickerViewer() == null);

        Rows.choose(w, sticker, I18n.t("message.addFavorite"));
        Person.Opened menu = Rows.menu(w, sticker);
        FxWait.until("now a favourite: its menu takes it away", () -> menu.texts().contains(I18n.t("message.removeFavorite")));
        menu.choose(I18n.t("sticker.showSet"));
        menu.closed();
        FxWait.until("its set in the side panel", () -> w.view.lookupAll(".button").stream()
                .anyMatch(n -> n instanceof javafx.scene.control.Labeled l && l.getText() != null && l.getText().contains("gatitos") && n.isVisible()));
    }

    private static @Nullable Stage stickerViewer() {
        for (Window x : Window.getWindows()) if (x instanceof Stage s && s.isShowing() && "Sticker".equals(s.getTitle())) return s;
        return null;
    }

    @Test
    @Covers("act:SAVE_LINK")
    void aLinkIsSavedFromItsMenu() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        Message link = Rows.newest(w, ANDRES, m -> m.body().startsWith("https://"));
        Person.Opened menu = Rows.menu(w, link);
        String start = I18n.t("message.saveLink", "\u0000").split("\u0000")[0];
        String item = FxWait.fx(menu::texts).stream().filter(t -> t.startsWith(start)).findFirst().orElseThrow();
        menu.choose(item);
        menu.closed();
        String saying = I18n.t("message.savingLink", "\u0000").split("\u0000")[0];
        FxWait.until("where it's saved is said", () -> Rows.toastNow(w).startsWith(saying));
    }

    @Test
    @Covers({"act:REPLY_WITH_AI", "act:FIX"})
    void theAiAnswersAMessageAndCorrectsOneOfMine() throws Exception {
        AiButtons.show(true);
        FxWait.onFx(() -> WindowViews.of(svc).composing().useReplyWriter(() -> prompt -> "Claro, el sábado sí"));
        Core.use(new app.unichat.assist.Assistance(() -> AiStandIn.program(prompt -> "Claro, el sábado sí")));
        WindowViews.of(svc).composing().useCorrector(() -> AiStandIn.program(prompt -> "creo que mañana no puedo"));
        PersonWindow w = window.open(svc, ANDRES);
        Message theirs = Rows.newest(w, ANDRES, m -> !m.outgoing() && m.type() == MessageType.TEXT);
        Rows.choose(w, theirs, I18n.t("message.replyWithAi"));
        javafx.scene.control.TextArea box = ComposerHands.box(w);
        FxWait.until("the draft in the box", () -> box.getText().equals("Claro, el sábado sí"));
        assertEquals(Rows.replying(theirs), ComposerHands.banner(w), "an answer to it");

        Message mine = Rows.newest(w, ANDRES, m -> m.outgoing() && m.type() == MessageType.TEXT);
        Rows.choose(w, mine, I18n.t("message.fix"));
        FxWait.until("corrected on the network", () -> mine.body().equals("creo que mañana no puedo"));
    }

    @Test
    @Covers("key:LOAD_OLDER")
    void theCommandBarLoadsOlderChats() throws Exception {
        PersonWindow w = window.open(svc, ANDRES);
        w.person.shortcut(KeyCode.K);
        Node field = w.find(".command-field");
        FxWait.until("the command bar has the keyboard", field::isFocused);
        w.person.type(I18n.t("olderChats.menu").replace("…", "").toLowerCase(java.util.Locale.ROOT));
        w.person.keys(KeyCode.ENTER);
        FxWait.until("the older chats' sheet", () -> w.view.lookup(".older-chats-sheet") != null);
    }
}
