package app.unichat.ui.media;

import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static app.unichat.ui.media.TestClips.inline;
import static app.unichat.ui.media.TestClips.playing;
import static app.unichat.ui.media.TestClips.window;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A clip's players failing (JavaFX's on Windows, about one good clip in ten, several in a row now and then), faked here
 * by {@link MediaPlayers#refusing}: fresh players a moment apart, then a copy ffmpeg makes ({@link PlayableCopy}, faked
 * too), then the fallback; in the chat and in the viewer. The wait after a failure {@link #refuse} made is waited at
 * once here ({@link #fakesAtOnce}, unless a test sets a waiter of its own); after one of the platform's own (the real
 * players that come after the fakes), the app's own, so a burst of them is waited out as in the app
 * (MovingPictureUiTest's early ends).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class PlayerTriesUiTest {
    /** The most failures in a row of one good clip CI's Windows saw: a new player still comes after them. */
    private static final int IN_A_ROW = 3;
    /**
     * The failures the chat's end-to-end test makes before the real players: one fewer than {@link #IN_A_ROW}, so the
     * platform failing the first real one too still plays (its failures come in runs; one real chance failed five runs in
     * one), its players then the app's waits apart ({@link #fakesAtOnce}).
     */
    private static final int MADE_TO_FAIL = IN_A_ROW - 1;
    private static final String INVALID = "ERROR_MEDIA_INVALID";
    /** A burst of failures three times as long as the old tries' waits, 150 + 300 + 600 ms, lasted. */
    private static final double BURST_MS = 3000;
    /** The players that fail through it: the waits after them, 250 + 500 + 1000 + 2000 ms, get past it. */
    private static final int BURST_TRIES = 4;

    @TempDir Path dir;
    private final List<String> logged = new CopyOnWriteArrayList<>();
    /** Whether the failure being told now is one {@link #refuse} made, not the platform's. Set and read on the FX thread. */
    private final AtomicBoolean faked = new AtomicBoolean();
    /** The waits after the test's fakes, added up rather than waited ({@link #failingFor}'s burst). */
    private final java.util.concurrent.atomic.AtomicLong fakesWaited = new java.util.concurrent.atomic.AtomicLong();
    /** How the waits after the platform's own failures are waited: the app's, or a test's recorder. */
    private volatile PlayerTries.Waiter appsWaiter = PlayerTries.PAUSE;
    /** What the fake converter was asked to convert. */
    private final List<Path> converted = new CopyOnWriteArrayList<>();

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

    @BeforeEach
    void listen() {
        MediaLog.sendTo(logged::add);
        PlayerTries.waitingWith(fakesAtOnce());
    }

    @AfterEach
    void putBack() throws Exception {
        MediaLog.sendTo(System.err::println);
        PlayerTries.waitingWith(PlayerTries.PAUSE);
        MediaPlayers.refusing(f -> null);
        PlayableCopy.convertingWith(PlayableCopy.FFMPEG);
        OwnPlayers.letGo(dir);
    }

    /** As many failures in a row as Windows' made, a new player comes after each, and no fallback. */
    @Test
    void afterAsManyFailuresAsWindowsMadeANewPlayerStillComes() {
        AtomicInteger again = new AtomicInteger();
        AtomicInteger fellBack = new AtomicInteger();
        PlayerTries.waitingWith((wait, then) -> then.run());
        PlayerTries tries = new PlayerTries("test", Path.of("clip.mp4"));
        for (int i = 0; i < IN_A_ROW; i++) tries.failed(INVALID, "the file", again::incrementAndGet, fellBack::incrementAndGet);
        assertEquals(IN_A_ROW, again.get(), "a new player after each");
        assertEquals(0, fellBack.get());
    }

    @Test
    void eachWaitIsTwiceTheOneBefore() {
        assertEquals(List.of(250L, 500L, 1000L, 2000L, 4000L), java.util.stream.IntStream.rangeClosed(1, PlayerTries.TRIES - 1)
                .mapToObj(i -> Math.round(PlayerTries.waitAfter(i).toMillis())).toList(), "about 8 s from the first to the last");
    }

    /**
     * Only the test's own failures are waited at once: after one of the platform's, the wait is the app's, spread over
     * its burst (with every wait at once, a clip's real players after the fakes all fell in one of Windows' bursts). A
     * fake that ended in the fallback, with no wait to read it, never passes for the next failure, in its turn or later.
     */
    @Test
    void afterThePlatformsOwnFailureTheWaitIsTheAppsEvenHere() throws Exception {
        Path clip = dir.resolve("clip.mp4");
        Path unreadable = dir.resolve("unreadable.mp4");
        Path missing = dir.resolve("missing.mp4"); // not refused: JavaFX's own failure, told from open() at once
        List<Long> appsWaits = new CopyOnWriteArrayList<>();
        appsWaiter = (wait, then) -> appsWaits.add(Math.round(wait.toMillis()));
        refuse(f -> f.equals(clip) ? INVALID : f.equals(unreadable) ? "MEDIA_UNSUPPORTED" : null);
        AtomicInteger again = new AtomicInteger();
        AtomicInteger fellBack = new AtomicInteger();
        PlayerTries tries = new PlayerTries("test", clip);
        FxWait.onFx(() -> MediaPlayers.open(clip, why -> tries.failed(why, "the file", again::incrementAndGet, fellBack::incrementAndGet)));
        FxWait.settled();
        assertEquals(1, again.get(), "the fake's next player at once");
        assertEquals(List.of(), appsWaits);
        FxWait.onFx(() -> {
            MediaPlayers.open(unreadable, why -> new PlayerTries("test", unreadable).failed(why, "the file", again::incrementAndGet, fellBack::incrementAndGet));
            MediaPlayers.open(missing, why -> new PlayerTries("test", missing).failed(why, "the file", again::incrementAndGet, fellBack::incrementAndGet));
        });
        assertEquals(List.of(Math.round(PlayerTries.waitAfter(1).toMillis())), appsWaits, "after a fallback, in the same turn");
        FxWait.onFx(() -> MediaPlayers.open(unreadable, why -> new PlayerTries("test", unreadable).failed(why, "the file", again::incrementAndGet, fellBack::incrementAndGet)));
        FxWait.settled();
        FxWait.onFx(() -> tries.failed(INVALID, "the file", again::incrementAndGet, fellBack::incrementAndGet)); // a real player's error, later
        assertEquals(List.of(Math.round(PlayerTries.waitAfter(1).toMillis()), Math.round(PlayerTries.waitAfter(2).toMillis())), appsWaits,
                "after a fallback, a turn later");
        assertEquals(1, again.get(), "no player before the app's waits are over");
        assertEquals(2, fellBack.get(), "the unreadable clip's, twice");
    }

    /** A burst of the platform's failures outlasting the old tries (~1 s of waits) is waited out: the clip plays, no copy. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aBurstOfFailuresLongerThanASecondIsWaitedOutInTheChat() throws Exception {
        Path clip = clip();
        failingFor(clip, BURST_MS);
        convertTo(null);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("plays after the burst, or its copy asked for", () -> playing(video.player(), clip) || !converted.isEmpty());
            assertTrue(logged.size() >= BURST_TRIES, "its players through the burst: " + logged);
            assertEquals(List.of(), converted, "no copy: the clip itself played");
            FxWait.until("no longer says it's preparing", () -> !preparing(video));
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aBurstOfFailuresLongerThanASecondIsWaitedOutInTheViewer() throws Exception {
        Path clip = clip();
        failingFor(clip, BURST_MS);
        convertTo(null);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays after the burst, or its copy asked for",
                    () -> playing((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER), clip) || !converted.isEmpty());
            assertTrue(logged.size() >= BURST_TRIES, "its players through the burst: " + logged);
            assertEquals(List.of(), converted, "no copy: the clip itself played");
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /**
     * Through every wait for a next player, the clip's and then its copy's, the viewer says "preparing the video…"; its
     * failure screen comes only once they all failed.
     */
    @Test
    void theViewerSaysItsPreparingThroughEveryTryAndFailsOnlyAfterAll() throws Exception {
        Path clip = clip();
        refuse(f -> INVALID);
        convertTo(dir.resolve("copy.mp4"));
        AtomicReference<@Nullable Stage> shown = new AtomicReference<>();
        List<String> during = new CopyOnWriteArrayList<>();
        PlayerTries.waitingWith((wait, then) -> Platform.runLater(() -> { // still the wait: what's shown meanwhile
            Stage v = shown.get();
            during.add(v == null ? "no viewer" : what(v.getScene().getRoot()));
            then.run();
        }));
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> {
            Stage v = VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { });
            shown.set(v);
            return v;
        });
        try {
            FxWait.until("the failure screen", () -> OwnPlayers.gaveUp(viewer));
            assertEquals(java.util.Collections.nCopies(2 * (PlayerTries.TRIES - 1), "preparing"), during, logged.toString());
            assertEquals(2 * PlayerTries.TRIES, logged.size(), "every player of the clip and of its copy first: " + logged);
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    /** The chat's tile says "preparing the video…" through every wait too; its file chip comes only after them all. */
    @Test
    void theChatSaysItsPreparingThroughEveryTryAndShowsTheFileOnlyAfterAll() throws Exception {
        Path clip = clip();
        refuse(f -> INVALID);
        convertTo(dir.resolve("copy.mp4"));
        Node chip = FxWait.fx(StackPane::new);
        AtomicReference<@Nullable InlineVideo> tile = new AtomicReference<>();
        List<String> during = new CopyOnWriteArrayList<>();
        PlayerTries.waitingWith((wait, then) -> Platform.runLater(() -> { // still the wait: what's shown meanwhile
            InlineVideo v = tile.get();
            during.add(v == null ? "no tile" : v.getChildren().contains(chip) ? "file" : what(v));
            then.run();
        }));
        Stage stage = window();
        InlineVideo video = inline(stage, clip, () -> chip);
        tile.set(video);
        try {
            FxWait.until("its file instead", () -> video.getChildren().equals(List.of(chip)));
            assertEquals(java.util.Collections.nCopies(2 * (PlayerTries.TRIES - 1), "preparing"), during, logged.toString());
            assertEquals(2 * PlayerTries.TRIES, logged.size(), "every player of the clip and of its copy first: " + logged);
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** Its first players failing, the clip plays with the first that doesn't: no copy made. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipWhosePlayersFailPlaysWithTheFirstOneThatDoesnt() throws Exception {
        Path clip = clip();
        AtomicInteger refused = new AtomicInteger();
        refuse(f -> f.equals(clip) && refused.getAndIncrement() < MADE_TO_FAIL ? INVALID : null);
        convertTo(null);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("plays", () -> playing(video.player(), clip));
            assertOnlyNewPlayers(refused.get());
            assertEquals(List.of(), converted, "no copy for a clip that played");
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** Every player of the clip failing, the copy ffmpeg makes plays in its place. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipWhosePlayersAllFailPlaysTheCopyFfmpegMade() throws Exception {
        Path clip = clip();
        Path copy = dir.resolve("copy.mp4");
        refuse(f -> f.equals(clip) ? INVALID : null);
        convertTo(copy);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("the copy plays", () -> playing(video.player(), copy));
            assertEquals(List.of(clip), converted);
            assertTheClipsPlayersThenTheCopys("inline video");
            assertTrue(FxWait.fx(() -> video.lookupAll(".progress-indicator").isEmpty()), "nothing says it's converting any more");
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** A codec JavaFX hasn't: no other player of it would play it, so the copy is made at once. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipNoPlayerCanReadIsCopiedAtOnce() throws Exception {
        Path clip = clip();
        Path copy = dir.resolve("copy.mp4");
        refuse(f -> f.equals(clip) ? "MEDIA_UNSUPPORTED" : null);
        convertTo(copy);
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("the copy plays", () -> playing(video.player(), copy));
            // no new player of a clip no player reads; the platform failing the copy's players, it got past (CI: Windows)
            assertTrue(logged.getFirst().contains("MEDIA_UNSUPPORTED") && logged.getFirst().endsWith("converting it"), logged.toString());
            assertEquals(1, logged.stream().filter(l -> !l.endsWith(" ms")).count(), "then only new players of the copy: " + logged);
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** While the copy is made it says so; its players failing too, the file chip comes, each failure logged. */
    @Test
    void aCopyWhosePlayersFailTooIsTheFileAndSaysItsBeingMadeMeanwhile() throws Exception {
        Path clip = clip();
        CountDownLatch made = new CountDownLatch(1);
        refuse(f -> INVALID);
        PlayableCopy.convertingWith((video, installing) -> {
            converted.add(video);
            made.await(); // the test lets it finish (JUnit's limit, if never)
            return dir.resolve("copy.mp4");
        });
        Stage stage = window();
        Node chip = FxWait.fx(StackPane::new);
        InlineVideo video = inline(stage, clip, () -> chip);
        try {
            FxWait.until("says it's being converted", () -> converting(video));
            made.countDown();
            FxWait.until("its file instead", () -> video.getChildren().equals(List.of(chip)));
            assertEquals(2 * PlayerTries.TRIES, logged.size(), "the clip's players, then the copy's: " + logged);
            assertTrue(logged.get(PlayerTries.TRIES - 1).endsWith("converting it"), logged.toString());
            assertTrue(logged.getLast().endsWith("file chip"), logged.toString());
        } finally {
            made.countDown();
            FxWait.onFx(stage::close);
        }
    }

    /** A converter that throws what it shouldn't still ends in the file chip: nothing says "converting" for good. */
    @Test
    void aCopyThatFailsAnyHowIsTheFile() throws Exception {
        Path clip = clip();
        refuse(f -> INVALID);
        PlayableCopy.convertingWith((video, installing) -> {
            throw new IllegalStateException("a converter's bug");
        });
        Stage stage = window();
        Node chip = FxWait.fx(StackPane::new);
        InlineVideo video = inline(stage, clip, () -> chip);
        try {
            FxWait.until("its file instead", () -> video.getChildren().equals(List.of(chip)));
            assertTrue(logged.getLast().contains("not converted (IllegalStateException)") && logged.getLast().endsWith("file chip"), logged.toString());
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /**
     * Scrolled away while its copy was made: the copy stops (ffmpeg's interrupted, its reading of a file too:
     * ClosedByInterruptException, no failure of it logged), and seen again it plays, with no "converting" left over it.
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aClipLetGoWhileCopiedStopsTheCopyAndLeavesNoSpinner() throws Exception {
        Path clip = clip();
        AtomicInteger refused = new AtomicInteger();
        refuse(f -> refused.getAndIncrement() < PlayerTries.TRIES ? INVALID : null);
        CountDownLatch never = new CountDownLatch(1);
        AtomicBoolean stopped = new AtomicBoolean();
        PlayableCopy.convertingWith((video, installing) -> {
            try {
                never.await();
            } catch (InterruptedException e) {
                stopped.set(true);
                Thread.currentThread().interrupt(); // as a read of a file stopped by it
                java.nio.channels.ClosedByInterruptException closed = new java.nio.channels.ClosedByInterruptException();
                closed.initCause(e);
                throw closed;
            }
            return video;
        });
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        StackPane root = (StackPane) stage.getScene().getRoot();
        try {
            FxWait.until("says it's being converted", () -> converting(video));
            FxWait.onFx(() -> root.getChildren().remove(video));
            FxWait.until("the copy stopped", stopped::get);
            PlayableCopy.settled(PlayableCopy.For.CHAT);
            assertTrue(logged.stream().noneMatch(l -> l.contains("not converted")), "a copy stopped is no failure: " + logged);
            FxWait.onFx(() -> root.getChildren().add(video));
            FxWait.until("plays again", () -> playing(video.player(), clip));
            assertFalse(FxWait.fx(() -> converting(video)), "no spinner over the clip");
        } finally {
            never.countDown();
            FxWait.onFx(stage::close);
        }
    }

    /** Scrolled away while it waited for its next player: none is made, nothing held open. */
    @Test
    void aClipLetGoBetweenPlayersGetsNoMore() throws Exception {
        Path clip = clip();
        AtomicInteger opened = new AtomicInteger();
        refuse(f -> {
            opened.incrementAndGet();
            return INVALID;
        });
        AtomicReference<@Nullable Runnable> next = new AtomicReference<>();
        PlayerTries.waitingWith((wait, then) -> next.set(then));
        Stage stage = window();
        InlineVideo video = inline(stage, clip, StackPane::new);
        try {
            FxWait.until("waits for its next player", () -> next.get() != null);
            FxWait.onFx(() -> ((StackPane) stage.getScene().getRoot()).getChildren().remove(video));
            FxWait.onFx(() -> java.util.Objects.requireNonNull(next.get()).run());
            assertEquals(1, opened.get(), "no player made for a clip let go");
            assertNull(FxWait.fx(video::player));
            assertEquals(0, MediaPlayers.holding(dir));
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    /** Closed while it waited for its next player: none is made. */
    @Test
    void aViewerClosedBetweenPlayersGetsNoMore() throws Exception {
        Path clip = clip();
        AtomicInteger opened = new AtomicInteger();
        refuse(f -> {
            opened.incrementAndGet();
            return INVALID;
        });
        AtomicReference<@Nullable Runnable> next = new AtomicReference<>();
        PlayerTries.waitingWith((wait, then) -> next.set(then));
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("waits for its next player", () -> next.get() != null);
            FxWait.onFx(viewer::close);
            FxWait.onFx(() -> java.util.Objects.requireNonNull(next.get()).run());
            assertEquals(1, opened.get(), "no player made for a viewer closed");
            assertEquals(0, MediaPlayers.holding(dir));
        } finally {
            FxWait.onFx(owner::close);
        }
    }

    /** A clip's copy being made in the chat holds up none for the viewer: each has its own. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void theViewersCopyDoesntWaitForTheChats() throws Exception {
        Path chatClip = clip();
        Path viewerClip = TestClips.mp4(dir.resolve("other.mp4"), 160, 120, 50);
        Path copy = dir.resolve("copy.mp4");
        refuse(f -> f.equals(chatClip) || f.equals(viewerClip) ? INVALID : null);
        CountDownLatch chatsDone = new CountDownLatch(1);
        PlayableCopy.convertingWith((video, installing) -> {
            if (video.equals(chatClip)) {
                chatsDone.await(); // never let finish: its clip let go stops it, or the test's end
                throw new IOException("not to be made");
            }
            return Files.copy(video, copy, StandardCopyOption.REPLACE_EXISTING);
        });
        Stage stage = window();
        InlineVideo video = inline(stage, chatClip, StackPane::new);
        @Nullable Stage viewer = null;
        try {
            FxWait.until("the chat's copy being made", () -> converting(video));
            viewer = FxWait.fx(() -> VideoViewer.show(stage, CompletableFuture.completedFuture(viewerClip), "clip", null, p -> { }));
            Stage shown = viewer;
            FxWait.until("the viewer's copy plays", () -> playing((MediaPlayer) shown.getProperties().get(VideoViewer.PLAYER), copy));
            assertTrue(FxWait.fx(() -> converting(video)), "the chat's still being made");
        } finally {
            Stage shown = viewer;
            FxWait.onFx(() -> {
                if (shown != null) shown.close();
                stage.close();
            });
            chatsDone.countDown(); // if closing it didn't stop it
        }
    }

    /** Closed while its copy was made, by a converter that doesn't stop: its failure shows nothing on the closed window. */
    @Test
    void aViewerClosedWhileCopyingShowsNoFailure() throws Exception {
        Path clip = clip();
        refuse(f -> INVALID);
        java.util.concurrent.Semaphore closed = new java.util.concurrent.Semaphore(0);
        AtomicBoolean asked = new AtomicBoolean();
        PlayableCopy.convertingWith((video, installing) -> {
            asked.set(true);
            closed.acquireUninterruptibly(); // a converter deaf to its cancelling (JUnit's limit, if never)
            boolean swallowed = Thread.interrupted(); // and to its interrupt: its failure comes as any other
            throw new IOException("ffmpeg can't read it" + (swallowed ? "" : " (not interrupted)"));
        });
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("its copy being made", asked::get);
            FxWait.onFx(viewer::close);
            closed.release();
            PlayableCopy.settled(PlayableCopy.For.VIEWER);
            FxWait.settled();
            assertTrue(FxWait.fx(() -> viewer.getScene().getRoot().lookupAll(".primary-button").isEmpty()), "no failure on a closed viewer");
        } finally {
            closed.release();
            FxWait.onFx(owner::close);
        }
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void theViewersPlayersFailingTheCopyPlays() throws Exception {
        Path clip = clip();
        Path copy = dir.resolve("copy.mp4");
        refuse(f -> f.equals(clip) ? INVALID : null);
        convertTo(copy);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("the copy plays", () -> playing((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER), copy));
            assertEquals(List.of(clip), converted);
            assertTheClipsPlayersThenTheCopys("video viewer");
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void theViewerPlaysWithTheFirstPlayerThatDoesnt() throws Exception {
        Path clip = clip();
        AtomicInteger refused = new AtomicInteger();
        refuse(f -> f.equals(clip) && refused.getAndIncrement() < IN_A_ROW ? INVALID : null);
        convertTo(null);
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("plays", () -> playing((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER), clip));
            assertOnlyNewPlayers(refused.get());
            assertEquals(List.of(), converted);
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    @Test
    void theViewersCopyFailingTooOffersTheSystemPlayer() throws Exception {
        Path clip = clip();
        refuse(f -> INVALID);
        convertTo(dir.resolve("copy.mp4"));
        Stage owner = window();
        Stage viewer = FxWait.fx(() -> VideoViewer.show(owner, CompletableFuture.completedFuture(clip), "clip", null, p -> { }));
        try {
            FxWait.until("offers another app", () -> viewer.getScene().getRoot().lookupAll(".primary-button").size() == 1);
            assertEquals(2 * PlayerTries.TRIES, logged.size(), logged.toString());
            assertTrue(logged.getLast().endsWith("failure screen"), logged.toString());
        } finally {
            FxWait.onFx(() -> {
                viewer.close();
                owner.close();
            });
        }
    }

    private Path clip() throws IOException {
        return TestClips.mp4(dir.resolve("clip.mp4"), 160, 120, 50);
    }

    /**
     * {@link MediaPlayers#open} fails each file {@code why} names a reason for, as the platform would, and the wait after
     * that failure is waited at once ({@link #fakesAtOnce}).
     */
    private void refuse(java.util.function.Function<Path, @Nullable String> why) {
        MediaPlayers.refusing(f -> {
            String refused = why.apply(f);
            faked.set(refused != null); // a player it lets be made fails later, if at all: the platform's
            // told at once from open(), its wait read in the same turn: one left unread (a fallback) ends with it
            if (refused != null) Platform.runLater(() -> faked.set(false));
            return refused;
        });
    }

    /**
     * The class's waiter: at once after a failure {@link #refuse} made (the wait added to {@link #fakesWaited}); after
     * the platform's own, as {@link #appsWaiter} (the app's {@link PlayerTries#PAUSE}): waiting those at once too put
     * every real player of a clip in one burst of Windows'.
     */
    private PlayerTries.Waiter fakesAtOnce() {
        return (wait, then) -> {
            if (faked.getAndSet(false)) {
                fakesWaited.addAndGet(Math.round(wait.toMillis()));
                Platform.runLater(then);
            } else {
                appsWaiter.after(wait, then);
            }
        };
    }

    /** The fake converter: notes what it was asked, and copies the clip asked to {@code to} (null: it's never asked). */
    private void convertTo(@Nullable Path to) {
        PlayableCopy.convertingWith((video, installing) -> {
            converted.add(video);
            if (to == null) throw new IOException("never asked");
            return Files.copy(video, to, StandardCopyOption.REPLACE_EXISTING);
        });
    }

    /** Whether {@code video} says its copy is being made. FX thread. */
    private static boolean converting(InlineVideo video) {
        return video.lookupAll(".progress-indicator").stream().anyMatch(n -> n instanceof ProgressIndicator p && I18n.t("video.preparing").equals(p.getAccessibleText()));
    }

    /** Whether {@code root} says "preparing the video…" in words, not only its spinner's. FX thread. */
    private static boolean preparing(javafx.scene.Parent root) {
        return root.lookupAll(".label").stream().anyMatch(n -> n instanceof javafx.scene.control.Label l && I18n.t("video.preparing").equals(l.getText()));
    }

    /** What {@code root} shows now: its failure screen, "preparing", or something else. FX thread. */
    private static String what(javafx.scene.Parent root) {
        if (root.lookup("." + VideoViewer.FAILED) != null) return "failure screen";
        return preparing(root) ? "preparing" : "neither: " + root.getChildrenUnmodifiable();
    }

    /**
     * Every player of {@code clip} fails until the waits after them add up to {@code ms}: a burst of the platform's, the
     * waits counted rather than waited ({@link #fakesAtOnce}).
     */
    private void failingFor(Path clip, double ms) {
        refuse(f -> f.equals(clip) && fakesWaited.get() < ms ? INVALID : null);
    }

    /**
     * The test's fakes, then only new players: those the platform failed after them too, with the app's waits, if it
     * did (had the app given up, the run would have ended); a player for each failure of the {@code opened}, the last
     * playing.
     */
    private void assertOnlyNewPlayers(int opened) {
        assertEquals(opened - 1, logged.size(), "a player for each failure and none after the one that plays: " + logged);
        for (int i = 0; i < logged.size(); i++) assertTrue(logged.get(i).endsWith(next(i + 1)), logged.get(i));
    }

    /**
     * Every player of the clip ({@code where}'s) failed, the last sending it to its copy; after that only new players of
     * the copy, those the platform failed, if it did.
     */
    private void assertTheClipsPlayersThenTheCopys(String where) {
        assertTrue(logged.size() >= PlayerTries.TRIES, logged.toString());
        for (int i = 0; i < PlayerTries.TRIES - 1; i++) assertTrue(logged.get(i).endsWith(next(i + 1)), logged.get(i));
        String last = logged.get(PlayerTries.TRIES - 1);
        assertTrue(last.contains(where) && last.endsWith("converting it"), logged.toString());
        for (int i = PlayerTries.TRIES; i < logged.size(); i++) assertTrue(logged.get(i).endsWith(next(i - PlayerTries.TRIES + 1)), "then only the copy's new players: " + logged);
    }

    private static String next(int failures) {
        return "trying a new player in " + Math.round(PlayerTries.waitAfter(failures).toMillis()) + " ms";
    }
}
