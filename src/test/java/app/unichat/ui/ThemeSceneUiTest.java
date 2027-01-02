package app.unichat.ui;

import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A closed window's scene is let go: the theme kept every scene it styled, and a window closed keeps its scene, so each
 * photo viewer, video, toast and settings window ever opened stayed in memory (80 test windows ran the run out of heap).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ThemeSceneUiTest {
    @Test
    void aClosedWindowsSceneIsLetGoAndOneShownAgainIsStyledAgain() throws Exception {
        TimelineWindow.toolkit();
        int before = FxWait.fx(Theme::registered);
        List<Stage> stage = new ArrayList<>(); // emptied at the end, so nothing of the test holds the window
        WeakReference<Scene> scene = FxWait.fx(() -> {
            Stage shown = new Stage();
            stage.add(shown);
            shown.setOpacity(0);
            Scene sc = new Scene(new StackPane(), 200, 100);
            Theme.register(sc); // before the window, as the app does
            shown.setScene(sc);
            shown.show();
            return new WeakReference<>(sc);
        });
        assertEquals(before + 1, FxWait.fx(Theme::registered), "followed while it shows");

        FxWait.onFx(stage.getFirst()::hide);
        assertEquals(before, FxWait.fx(Theme::registered), "let go when hidden");
        FxWait.onFx(stage.getFirst()::show);
        assertEquals(before + 1, FxWait.fx(Theme::registered), "shown again (from the tray): followed again");

        FxWait.onFx(() -> {
            stage.getFirst().close();
            stage.clear();
        });
        FxWait.settled();
        FxWait.until("the closed window's scene is collected", () -> app.unichat.Collected.gone(scene));
    }

    /**
     * A root put in a scene is styled as the core's look the window holds, the core asked nothing: the main view, once
     * made, was styled from the preferences, undoing the look it had just applied and waiting on the core there.
     */
    @Test
    void aSceneStyledAgainIsTheLookHeldAndAsksTheCoreNothing() throws Exception {
        TimelineWindow.toolkit();
        app.unichat.api.Preferences before = app.unichat.api.Core.preferences();
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        app.unichat.api.MemoryPreferences memory = new app.unichat.api.MemoryPreferences();
        memory.setTheme(app.unichat.api.Preferences.Theme.LIGHT); // the preferences say light; the core's look, dark
        app.unichat.api.Appearance.Look plain = TestLooks.plain(true);
        app.unichat.api.Appearance.Look dark = new app.unichat.api.Appearance.Look(plain.language(), app.unichat.api.Preferences.Theme.DARK,
                plain.accent(), plain.textScale(), plain.highContrast(), plain.systemHighContrast(), plain.readableFont(), plain.wideSpacing(),
                plain.reduceMotion(), plain.systemReducedMotion(), plain.strongFocus(), plain.compactList(), plain.networkBadges(),
                plain.alwaysShowActions(), plain.aiButtons(), plain.showInDock(), plain.suggestStickers());
        Stage[] shown = new Stage[1];
        try {
            StackPane root = FxWait.fx(() -> {
                Theme.applyAll(dark);
                Stage s = new Stage();
                shown[0] = s;
                s.setOpacity(0);
                Scene sc = new Scene(new StackPane(), 200, 100);
                Theme.register(sc);
                s.setScene(sc);
                s.show();
                StackPane next = new StackPane();
                sc.setRoot(next); // a new view, as the app puts one
                return next;
            });
            app.unichat.api.Core.use((app.unichat.api.Preferences) java.lang.reflect.Proxy.newProxyInstance(
                    Thread.currentThread().getContextClassLoader(), new Class<?>[] {app.unichat.api.Preferences.class}, (p, m, a) -> {
                        asked.incrementAndGet();
                        return m.invoke(memory, a);
                    }));
            FxWait.onFx(Theme::restyle);
            org.junit.jupiter.api.Assertions.assertTrue(FxWait.fx(() -> root.getStyleClass().contains("dark")), "the look held: dark");
            assertEquals(0, asked.get(), "the core asked nothing");
        } finally {
            app.unichat.api.Core.use(before);
            FxWait.onFx(() -> {
                Theme.forget();
                if (shown[0] != null) shown[0].close();
            });
        }
    }
}
