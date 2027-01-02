package app.unichat.ui.settings;

import app.unichat.api.Appearance;
import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.Theme;
import app.unichat.ui.timeline.AiReplyButton;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Java window follows the core's look: the theme, the AI's buttons and the language, then it draws again. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class LookFollowerUiTest {
    @BeforeAll
    static void toolkit() throws Exception {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
    }

    private static Appearance.Look look(String language, boolean aiButtons) {
        Preferences p = Core.preferences();
        return new Appearance.Look(language, p.theme(), p.accent(), p.fontScale(), p.highContrast(), false, p.readableFont(),
                p.wideSpacing(), p.reduceMotion(), false, p.strongFocus(), p.compactList(), p.showNetworkBadges(),
                p.alwaysShowMessageActions(), aiButtons, p.showInDock(), p.suggestStickers());
    }

    /** A core that keeps the window's listener, to tell it a look by hand. */
    private static final class Told implements Appearance {
        volatile @Nullable Consumer<Look> heard;
        private final Look now;

        Told() { this(LookFollowerUiTest.look("es", false)); }

        /** A core whose look is {@code now}. */
        Told(Look now) { this.now = now; }

        @Override public Look look() { return now; }

        @Override public void onChanged(@Nullable Consumer<Look> l) { heard = l; }
    }

    @Test
    void aLookAppliesTheThemeTheButtonsAndTheLanguage() throws Exception {
        Preferences.Theme theme = Core.preferences().theme();
        String language = I18n.locale().getLanguage();
        boolean shown = AiReplyButton.SHOWN.get();
        boolean enabled = Core.ai().enabled();
        VBox root = new VBox();
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(root, 200, 100));
            Theme.register(s.getScene());
            s.show();
            return s;
        });
        Told core = new Told();
        AtomicInteger drawn = new AtomicInteger();
        Runnable stop = FxWait.fx(() -> LookFollower.followWhileSeen(root, core, core.look(), drawn::incrementAndGet));
        try {
            Core.ai().setEnabled(!shown); // the core agrees with the look told: any window following it hears the same
            Core.preferences().setTheme(Preferences.Theme.DARK);
            Consumer<Appearance.Look> told = app.unichat.Present.of(core.heard); // the window listens
            told.accept(look("en", !shown));
            FxWait.settled();
            FxWait.onFx(() -> {
                assertTrue(root.getStyleClass().contains("dark"), "the theme applied");
                assertEquals(!shown, AiReplyButton.SHOWN.get(), "the AI's buttons");
                assertEquals("en", I18n.locale().getLanguage(), "the language");
                assertEquals(1, drawn.get(), "drawn again once");
            });
        } finally {
            FxWait.onFx(stop::run);
            assertNull(core.heard, "stopped, nothing listens");
            Core.preferences().setTheme(theme);
            Core.ai().setEnabled(enabled);
            FxWait.onFx(() -> {
                I18n.use(language);
                AiReplyButton.SHOWN.set(shown); // lesson-ok: ai-buttons-by-hand, put back with the core's setting above
                Theme.applyAll();
                stage.close();
            });
        }
    }

    /**
     * The core tells only a look other than the one as the window began listening: one that changed after the window read
     * its look and before it listened is found as it begins, and applied once the window is seen.
     */
    @Test
    void aLookChangedBetweenReadingItAndListeningIsApplied() throws Exception {
        boolean shown = AiReplyButton.SHOWN.get();
        VBox root = new VBox();
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(root, 200, 100));
            return s;
        });
        Told core = new Told(look(I18n.locale().getLanguage(), !shown));
        AtomicInteger drawn = new AtomicInteger();
        Appearance.Look read = look(I18n.locale().getLanguage(), shown); // what the window took as it was made
        Runnable stop = FxWait.fx(() -> LookFollower.followWhileSeen(root, core, read, drawn::incrementAndGet));
        try {
            FxWait.onFx(() -> assertEquals(0, drawn.get(), "not seen yet: nothing applied"));
            FxWait.onFx(stage::show);
            FxWait.onFx(() -> {
                assertEquals(!shown, AiReplyButton.SHOWN.get(), "the look as it is now, though never told");
                assertEquals(1, drawn.get(), "drawn again once");
            });
        } finally {
            FxWait.onFx(() -> {
                stop.run();
                AiReplyButton.SHOWN.set(shown); // lesson-ok: ai-buttons-by-hand, the window's own, put back
                stage.close();
            });
        }
    }

    /** The same look as the window read: nothing to apply, nothing drawn again. */
    @Test
    void theLookAsReadIsNotAppliedAgain() throws Exception {
        VBox root = new VBox();
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(root, 200, 100));
            s.show();
            return s;
        });
        Told core = new Told();
        AtomicInteger drawn = new AtomicInteger();
        Runnable stop = FxWait.fx(() -> LookFollower.followWhileSeen(root, core, core.look(), drawn::incrementAndGet));
        try {
            FxWait.settled();
            FxWait.onFx(() -> assertEquals(0, drawn.get(), "the look read is the look now"));
        } finally {
            FxWait.onFx(() -> {
                stop.run();
                stage.close();
            });
        }
    }

    /**
     * A look the window has already is never applied again: one changed between reading and listening, taken as the window
     * is seen, and then told by the core (as it is, a pause later) drew the window whole twice.
     */
    @Test
    void aLookTheWindowHasIsNotAppliedAgainWhenTold() throws Exception {
        boolean shown = AiReplyButton.SHOWN.get();
        VBox root = new VBox();
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(root, 200, 100));
            s.show();
            return s;
        });
        Appearance.Look changed = look(I18n.locale().getLanguage(), !shown);
        Told core = new Told(changed);
        AtomicInteger drawn = new AtomicInteger();
        Runnable stop = FxWait.fx(() -> LookFollower.followWhileSeen(root, core, look(I18n.locale().getLanguage(), shown),
                drawn::incrementAndGet));
        try {
            FxWait.onFx(() -> assertEquals(1, drawn.get(), "seen: the look changed in between, applied"));
            Consumer<Appearance.Look> told = app.unichat.Present.of(core.heard);
            told.accept(changed); // the core's tell of that same change
            FxWait.settled();
            FxWait.onFx(() -> assertEquals(1, drawn.get(), "the same look told: not drawn again"));
            told.accept(look(I18n.locale().getLanguage(), shown));
            FxWait.settled();
            FxWait.onFx(() -> {
                assertEquals(2, drawn.get(), "another look: drawn again");
                assertEquals(shown, AiReplyButton.SHOWN.get());
            });
        } finally {
            FxWait.onFx(() -> {
                stop.run();
                AiReplyButton.SHOWN.set(shown); // lesson-ok: ai-buttons-by-hand, the window's own, put back
                stage.close();
            });
        }
    }

    /** A look told while nobody sees the window waits: a window left behind never puts back a language changed since. */
    @Test
    void aLookToldWhileTheWindowIsntSeenWaitsUntilItIs() throws Exception {
        boolean shown = AiReplyButton.SHOWN.get();
        VBox root = new VBox();
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(root, 200, 100));
            s.show();
            return s;
        });
        Told core = new Told(look(I18n.locale().getLanguage(), shown)); // the look the window has
        AtomicInteger drawn = new AtomicInteger();
        Runnable stop = FxWait.fx(() -> LookFollower.followWhileSeen(root, core, core.look(), drawn::incrementAndGet));
        try {
            FxWait.onFx(stage::hide);
            Consumer<Appearance.Look> told = app.unichat.Present.of(core.heard);
            told.accept(look(I18n.locale().getLanguage(), shown));
            told.accept(look(I18n.locale().getLanguage(), !shown));
            FxWait.settled();
            FxWait.onFx(() -> {
                assertEquals(0, drawn.get(), "not seen: nothing applied");
                assertEquals(shown, AiReplyButton.SHOWN.get());
            });
            FxWait.onFx(stage::show);
            FxWait.onFx(() -> {
                assertEquals(!shown, AiReplyButton.SHOWN.get(), "seen again: the last look told");
                assertEquals(1, drawn.get(), "applied once");
            });
        } finally {
            FxWait.onFx(() -> {
                stop.run();
                AiReplyButton.SHOWN.set(shown); // lesson-ok: ai-buttons-by-hand, the window's own, put back
                stage.close();
            });
            assertNull(core.heard, "stopped, nothing listens");
        }
    }
}
