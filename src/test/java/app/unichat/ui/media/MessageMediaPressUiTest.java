package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.api.Transcript;
import app.unichat.api.Transcription;
import app.unichat.model.MessageType;
import app.unichat.service.ScriptedChatService;
import app.unichat.support.Opening;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.Waits;
import javafx.scene.Node;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a message's media does in the chat, pressed as a person does: its photo, its file, its voice note's "transcribe". */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MessageMediaPressUiTest {
    private static final String NOTE = "demo://voice-note.ogg";

    @TempDir
    Path dir;
    private @Nullable PersonWindow w;
    private final ScriptedChatService svc = new ScriptedChatService();
    private final Opening.Opener openerBefore = Opening.opener();
    private final Transcription transcriptionBefore = Core.transcription();
    private final List<String> transcribing = new CopyOnWriteArrayList<>();

    /** Transcripts the test decides: none yet, each asked for written down. */
    private final class Asked implements Transcription {
        @Override public @Nullable Transcript state(@Nullable String mediaUrl) { return null; }
        @Override public void addListener(Runnable l) { /* nothing loads in this fake */ }
        @Override public void removeListener(Runnable l) { /* nothing loads in this fake */ }
        @Override public void request(String mediaUrl) { transcribing.add(mediaUrl); }
        @Override public void requestAhead(String mediaUrl) { /* nothing to fetch ahead */ }
        @Override public @Nullable String await(String mediaUrl, java.time.Duration timeout) { return null; }
    }

    @BeforeEach
    void open() throws Exception {
        Core.use(new Asked());
        w = PersonWindow.open(svc, PersonWindow.FAMILY);
    }

    @AfterEach
    void close() throws Exception {
        try {
            FxWait.onFx(() -> List.copyOf(Window.getWindows()).stream().filter(MessageMediaPressUiTest::isViewer).forEach(Window::hide));
            Present.of(w).close();
        } finally {
            Opening.openWith(openerBefore);
            Core.use(transcriptionBefore);
        }
    }

    private static boolean isViewer(Window v) {
        return v.isShowing() && v.getScene() != null && v.getScene().getRoot().getStyleClass().contains("media-viewer");
    }

    /**
     * The newest of what {@code selector} finds drawn in the chat, on screen: the message just received. The list keeps
     * cells it isn't showing (hidden, wherever they were): those are never what a person sees.
     */
    private Node newest(String selector) throws InterruptedException {
        PersonWindow pw = Present.of(w);
        FxWait.until(selector + " on screen", () -> !onScreen(pw, selector).isEmpty());
        FxWait.settled();
        return FxWait.fx(() -> onScreen(pw, selector).stream()
                .max(java.util.Comparator.comparingDouble(n -> n.localToScene(n.getBoundsInLocal()).getMinY())).orElseThrow());
    }

    /**
     * What {@code selector} finds wholly inside the timeline's view: the list keeps cells it isn't showing, and a message
     * just in can sit below the view (behind the composer) until the list has scrolled to it.
     */
    private static List<Node> onScreen(PersonWindow pw, String selector) {
        return pw.view.lookupAll(selector).stream().filter(n -> {
            for (Node a = n; a != null; a = a.getParent()) if (!a.isVisible()) return false;
            @Nullable Node list = n;
            while (list != null && !(list instanceof javafx.scene.control.ListView<?>)) list = list.getParent();
            return list != null && list.localToScene(list.getBoundsInLocal()).contains(n.localToScene(n.getBoundsInLocal()));
        }).toList();
    }

    /** Pressed as a person does, and until {@code effect}: when it never comes, what the windows heard of the press. */
    private void pressUntil(Node n, String effect, java.util.concurrent.Callable<Boolean> done) throws InterruptedException {
        List<String> heard = Waits.mouseHeard();
        Present.of(w).person.press(n);
        Waits.until(effect, done, () -> "pressed " + n.localToScreen(n.getBoundsInLocal()) + ", heard " + heard + ", windows "
                + Window.getWindows().stream().filter(Window::isShowing).map(v -> v.getClass().getSimpleName() + "@"
                + v.getX() + "," + v.getY() + " " + v.getWidth() + "x" + v.getHeight()).toList());
    }

    @Test
    @Covers("media/MessageMedia.java:clickable.box.setOnMouseReleased")
    void aPhotoPressedOnceOpensItsViewer() throws Exception {
        svc.receive(PersonWindow.FAMILY, m -> {
            m.setType(MessageType.IMAGE);
            m.setMediaUrl("demo://foto-press");
            m.setBody("foto.png");
            m.setSize(400, 300);
        });
        Node photo = newest(".media-box");
        Person.accessible(photo);
        pressUntil(photo, "the viewer opens", () -> Window.getWindows().stream().anyMatch(MessageMediaPressUiTest::isViewer));
    }

    @Test
    @Covers("media/MessageMedia.java:fileNode.box.setOnMouseClicked")
    void aFilesChipPressedOpensItWithTheSystemsApp() throws Exception {
        CompletableFuture<Path> opened = new CompletableFuture<>();
        Opening.openWith(opened::complete);
        Path doc = Files.writeString(dir.resolve("informe.txt"), "el informe");
        svc.receive(PersonWindow.FAMILY, m -> {
            m.setType(MessageType.FILE);
            m.setMediaUrl(doc.toUri().toString());
            m.setFileName("informe.txt");
            m.setBody("informe.txt");
            m.setFileSize(10);
        });
        Node chip = newest(".file-chip");
        Person.accessible(chip);
        pressUntil(chip, "the file goes to the system's app", opened::isDone);
        assertEquals(doc, opened.get(), "the file, to the system's app");
    }

    @Test
    @Covers("media/MessageMedia.java:transcriptNode.action")
    void transcribeUnderAVoiceNoteAsksTheCore() throws Exception {
        svc.receive(PersonWindow.FAMILY, m -> {
            m.setType(MessageType.AUDIO);
            m.setMediaUrl(NOTE);
            m.setMimeType("audio/ogg");
            m.setFileName("nota.ogg");
            m.setBody("nota.ogg");
            m.setFileSize(9000);
        });
        Node transcribe = newest(".transcript-action");
        Person.accessible(transcribe);
        assertTrue(FxWait.fx(() -> !transcribe.isFocusTraversable()), "rows are reached whole: T or the message's menu transcribes it");
        Present.of(w).person.press(transcribe);
        assertEquals(List.of(NOTE), transcribing, "asked of the core");
    }
}
