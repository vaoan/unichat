package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.Theme;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.MediaSource;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import app.unichat.Present;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Real playback of a real voice note, silently. {@code ./mvnw test -Dtest=AudioUiTest -Dunichat.uiTests=true}. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AudioUiTest {
    @TempDir Path dir;
    private final List<String> toasts = new ArrayList<>();
    private AudioPlayback playback;

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    /** Every player of the test's files let go before JUnit deletes them (one being disposed holds its file on Windows). */
    @org.junit.jupiter.api.AfterEach
    void everyPlayerLetGo() throws Exception {
        FxWait.onFx(playback::stop);
        OwnPlayers.letGo(dir);
    }

    @BeforeEach
    void player() throws Exception {
        Path note = dir.resolve("nota.ogg");
        try (InputStream in = AudioUiTest.class.getResourceAsStream("/app/unichat/demo/voice-note.ogg")) {
            Files.copy(in, note);
        }
        MediaSource source = (url, w, h) -> "mxc://s/roto".equals(url)
                ? CompletableFuture.failedFuture(new java.io.IOException("no"))
                : CompletableFuture.completedFuture(note);
        playback = fx(() -> {
            AudioPlayback p = new AudioPlayback(source, toasts::add);
            p.setVolume(0);
            return p;
        });
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }

    private static void await(Callable<Boolean> c, String what) {
        FxWait.until(what, c);
    }

    private static Message audio(String id, String url) {
        Message m = new Message(id, "!c", "@a:s", "Ana", false, Instant.EPOCH);
        m.setType(MessageType.AUDIO);
        m.setMediaUrl(url);
        return m;
    }

    /** Playing, or failed to: a failure ends the wait at once and says so (it waited to the limit on a machine with no sound). */
    private void awaitPlaying(Message m) {
        await(() -> !toasts.isEmpty() || (playback.isCurrent(m) && playback.state() == AudioPlayback.State.PLAYING), m.id() + " plays");
        assertEquals(List.of(), toasts, m.id() + " didn't play");
    }

    /**
     * A player let go lives until it's heard stopped (MediaPlayers.letGo), and its status still came: a PLAYING of the
     * one let go said the next one, still loading, was playing (the review).
     */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerLetGoSaysNothingOfTheOneComingNext() throws Exception {
        Path note = dir.resolve("nota.ogg");
        CompletableFuture<Path> never = new CompletableFuture<>();
        MediaSource source = (url, w, h) -> "mxc://s/b".equals(url) ? never : CompletableFuture.completedFuture(note);
        AudioPlayback pb = fx(() -> {
            AudioPlayback p = new AudioPlayback(source, toasts::add);
            p.setVolume(0);
            return p;
        });
        Message a = audio("$a", "mxc://s/a");
        Message b = audio("$b", "mxc://s/b");
        FxWait.onFx(() -> pb.toggle(a, null));
        await(() -> !toasts.isEmpty() || pb.state() == AudioPlayback.State.PLAYING, "a plays");
        javafx.scene.media.MediaPlayer first = fx(() -> Present.of(pb.player()));
        java.util.concurrent.CountDownLatch held = new java.util.concurrent.CountDownLatch(1);
        MediaPlayers.beforeDisposing(d -> { // kept until it's checked: a disposed player says nothing more
            try {
                held.await(); // let go in the finally below
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            FxWait.onFx(() -> pb.toggle(b, null));
            await(() -> first.getStatus() == javafx.scene.media.MediaPlayer.Status.STOPPED, "a let go");
            FxWait.onFx(first::play); // a PLAYING of the one let go, heard after b began
            await(() -> first.getStatus() == javafx.scene.media.MediaPlayer.Status.PLAYING, "a heard playing");
            FxWait.settled();
            assertEquals(AudioPlayback.State.LOADING, fx(pb::state), "b is still on its way");
            FxWait.onFx(first::stop);
            await(() -> first.getStatus() == javafx.scene.media.MediaPlayer.Status.STOPPED, "a stopped again");
        } finally {
            held.countDown();
            MediaPlayers.beforeDisposing(d -> { });
            FxWait.onFx(pb::stop);
        }
    }

    @TestTemplate
    @GoodClipsPlay
    void onlyOnePlaysAtATime() throws Exception {
        Message a = audio("$a", "mxc://s/a");
        Message b = audio("$b", "mxc://s/b");
        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        FxWait.onFx(() -> playback.toggle(b, null));
        awaitPlaying(b);
        assertFalse(fx(() -> playback.isCurrent(a)));
        FxWait.onFx(playback::stop);
    }

    @TestTemplate
    @GoodClipsPlay
    void theSameOnePausesAndResumes() throws Exception {
        Message a = audio("$a", "mxc://s/a");
        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        FxWait.onFx(() -> playback.toggle(a, null));
        await(() -> playback.state() == AudioPlayback.State.PAUSED, "paused");
        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        FxWait.onFx(playback::stop);
    }

    /**
     * The end as the player says it: its end-of-media event, then the time it reports reaching the end (a seek that lands
     * there may never get the event). Told by the test, not waited for: the note playing to its end ran on the computer's
     * sound clock, and on a busy Mac the end, or the FX thread, never came (it waited to JUnit's limit, 2026-12-23).
     */
    @TestTemplate
    @GoodClipsPlay
    void atTheEndItsGone() throws Exception {
        Message a = audio("$a", "mxc://s/a");
        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        FxWait.onFx(() -> Present.of(Present.of(playback.player()).getOnEndOfMedia()).run());
        assertNull(fx(playback::current), "the end of the media ends it");
        assertNull(fx(playback::state));

        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        FxWait.onFx(() -> {
            javafx.scene.media.MediaPlayer p = Present.of(playback.player());
            playback.reached(p, p.getTotalDuration());
        });
        await(() -> playback.current() == null, "the time at its end ends it too");
    }

    /** An end heard late from a player already let go never stops the next one. */
    @TestTemplate
    @GoodClipsPlay
    void anOldPlayersEndLeavesTheNextOnePlaying() throws Exception {
        Message a = audio("$a", "mxc://s/a");
        Message b = audio("$b", "mxc://s/b");
        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        Runnable oldEnd = fx(() -> Present.of(Present.of(playback.player()).getOnEndOfMedia()));
        FxWait.onFx(() -> playback.toggle(b, null));
        awaitPlaying(b);
        FxWait.onFx(oldEnd::run);
        assertTrue(fx(() -> playback.isCurrent(b)), "b plays on");
        FxWait.onFx(playback::stop);
    }

    /**
     * A player is let go off the FX thread: a native player's end can take its time (the sound device), and the window
     * waited on it with every frame.
     */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerIsLetGoOffTheFxThread() throws Exception {
        Message a = audio("$a", "mxc://s/a");
        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        javafx.scene.media.MediaPlayer p = fx(() -> Present.of(playback.player()));
        java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
        MediaPlayers.LET_GO.execute(() -> {
            try {
                hold.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        try {
            FxWait.onFx(playback::stop);
            assertNull(fx(playback::current), "stopped at once");
            assertTrue(fx(() -> p.getStatus() != javafx.scene.media.MediaPlayer.Status.DISPOSED), "its player not let go on the FX thread");
        } finally {
            hold.countDown();
        }
        await(() -> p.getStatus() == javafx.scene.media.MediaPlayer.Status.DISPOSED, "then let go");
    }

    /**
     * Letting a player go off the FX thread makes it say DISPOSED there: what listens to it (the row's button, the
     * video's controls) must not hear it, or they draw from that thread (CI's "media-let-go: Not on FX application thread").
     */
    @TestTemplate
    @GoodClipsPlay
    void aPlayerLetGoSaysNothingMoreOffTheFxThread() throws Exception {
        Message a = audio("$a", "mxc://s/a");
        FxWait.onFx(() -> playback.toggle(a, null));
        awaitPlaying(a);
        javafx.scene.media.MediaPlayer p = fx(() -> Present.of(playback.player()));
        List<String> offFx = new java.util.concurrent.CopyOnWriteArrayList<>();
        Runnable heard = () -> {
            if (!Platform.isFxApplicationThread()) offFx.add(Thread.currentThread().getName());
        };
        FxWait.onFx(() -> playback.addListener(heard));
        try {
            FxWait.onFx(playback::stop);
            await(() -> p.getStatus() == javafx.scene.media.MediaPlayer.Status.DISPOSED, "let go");
            FxWait.settled(); // what the dispose set off, said
            assertEquals(List.of(), offFx, "heard off the FX thread");
        } finally {
            FxWait.onFx(() -> playback.removeListener(heard));
        }
    }

    @Test
    void whatCantBeHadSaysSo() throws Exception {
        Message a = audio("$a", "mxc://s/roto");
        FxWait.onFx(() -> playback.toggle(a, null));
        await(() -> playback.current() == null, "gave up");
        await(() -> toasts.contains("No se pudo reproducir el audio"), "said so");
    }

    @TestTemplate
    @GoodClipsPlay
    void theBarFollowsItAndControlsItFromAnotherChat() throws Exception {
        Chat chat = new Chat("!c");
        chat.setTitle("Familia");
        List<Chat> opened = new ArrayList<>();
        StackPane[] holder = new StackPane[1];
        AudioBar bar = fx(() -> new AudioBar(playback, opened::add));
        Stage stage = fx(() -> {
            holder[0] = new StackPane();
            Stage s = new Stage();
            Scene scene = new Scene(new VBox(bar, holder[0]), 700, 300);
            Theme.register(scene);
            s.setScene(scene);
            s.show();
            return s;
        });
        assertFalse(fx(bar::isVisible), "nothing to control yet");
        Message a = audio("$a", "mxc://s/a");
        FxWait.onFx(() -> playback.toggle(a, chat));
        awaitPlaying(a);
        assertTrue(fx(bar::isVisible));
        FxWait.onFx(() -> bar.lookupAll(".hyperlink").forEach(n -> ((javafx.scene.control.Hyperlink) n).fire()));
        assertEquals(List.of(chat), opened);

        FxWait.onFx(() -> ((Button) bar.lookup(".audio-toggle")).fire());
        await(() -> playback.state() == AudioPlayback.State.PAUSED, "the bar pauses it");
        FxWait.onFx(() -> ((Button) bar.lookup(".audio-toggle")).fire());
        awaitPlaying(a);
        FxWait.onFx(() -> {
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(stage.getScene().snapshot(null), null), "png",
                    Path.of(System.getProperty("java.io.tmpdir"), "unichat-audio-bar.png").toFile());
        });
        FxWait.onFx(() -> bar.getChildren().stream().filter(n -> n instanceof Button).map(n -> (Button) n).forEach(Button::fire));
        assertNull(fx(playback::current));
        assertFalse(fx(bar::isVisible));
        FxWait.onFx(stage::close);
    }

    @TestTemplate
    @GoodClipsPlay
    void itKeepsPlayingWhenYouChangeChatAndTheBarStillControlsIt() throws Exception {
        app.unichat.service.MockChatService svc = new app.unichat.service.MockChatService();
        Stage[] stage = new Stage[1];
        MainView view = fx(() -> {
            stage[0] = new Stage();
            MainView v = new MainView(svc, stage[0], () -> { }, url -> { });
            v.audio().setVolume(0);
            Scene sc = new Scene(v, 1100, 760);
            Theme.register(sc);
            stage[0].setScene(sc);
            stage[0].show();
            v.openChatId("!family:demo");
            return v;
        });
        AudioPlayback audio = view.audio();
        await(() -> view.lookup(".timeline .audio-toggle") != null, "the voice note shows its player");
        FxWait.settled(); // the timeline done drawing, so the button pressed is the one that stays
        // Paused the moment it plays: the demo note lasts 2 s, and pausing a while after "plays" (a screenshot of the
        // window in between) found it over on a loaded machine, so "paused" never came (a full run, 2026-11-28).
        // Paused, it must still be there after changing chats, and the bar must start it again.
        java.util.concurrent.atomic.AtomicBoolean once = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable pauseWhenItPlays = () -> {
            if (audio.state() == AudioPlayback.State.PLAYING && once.compareAndSet(false, true)) audio.pause();
        };
        FxWait.onFx(() -> audio.addListener(pauseWhenItPlays));
        FxWait.onFx(() -> ((Button) view.lookup(".timeline .audio-toggle")).fire());
        await(() -> once.get() && audio.state() != AudioPlayback.State.PLAYING, "plays, then pauses");
        FxWait.onFx(() -> audio.removeListener(pauseWhenItPlays));
        assertEquals(AudioPlayback.State.PAUSED, fx(audio::state));
        assertEquals("!family:demo", fx(() -> Present.of(audio.chat()).id()));
        FxWait.onFx(() -> {
            javax.imageio.ImageIO.write(javafx.embed.swing.SwingFXUtils.fromFXImage(view.getScene().snapshot(null), null), "png",
                    Path.of(System.getProperty("java.io.tmpdir"), "unichat-audio-window.png").toFile());
        });
        FxWait.onFx(() -> view.openChatId("!andres:demo"));
        FxWait.settled(); // the other chat fully shown
        assertEquals(AudioPlayback.State.PAUSED, fx(audio::state), "changing chats doesn't stop it");
        assertEquals("!family:demo", fx(() -> Present.of(audio.chat()).id()));
        Node bar = fx(() -> view.lookup(".audio-bar"));
        assertTrue(fx(bar::isVisible));
        // Seen playing by a listener: the rest of a 2 s note may be over before a look at it comes.
        java.util.concurrent.atomic.AtomicBoolean playedAgain = new java.util.concurrent.atomic.AtomicBoolean();
        Runnable seen = () -> {
            if (audio.state() == AudioPlayback.State.PLAYING) playedAgain.set(true);
        };
        FxWait.onFx(() -> audio.addListener(seen));
        FxWait.onFx(() -> ((Button) bar.lookup(".audio-toggle")).fire());
        await(playedAgain::get, "the bar controls it from the other chat");
        FxWait.onFx(() -> {
            audio.removeListener(seen);
            audio.stop();
            stage[0].close();
            svc.stop();
        });
    }

    @TestTemplate
    @GoodClipsPlay
    void aRowThatLeavesStopsListening() throws Exception {
        Message a = audio("$a", "mxc://s/a");
        StackPane root = fx(StackPane::new);
        Stage stage = fx(() -> {
            Stage s = new Stage();
            s.setScene(new Scene(root, 300, 100));
            s.show();
            return s;
        });
        int before = fx(playback::listenerCount);
        Node controls = fx(() -> {
            AudioControls c = new AudioControls(playback, () -> a, () -> playback.toggle(a, null));
            root.getChildren().add(c);
            return c;
        });
        assertEquals(before + 1, fx(playback::listenerCount));
        fx(() -> root.getChildren().remove(controls));
        assertEquals(before, fx(playback::listenerCount));
        FxWait.onFx(stage::close);
    }
}
