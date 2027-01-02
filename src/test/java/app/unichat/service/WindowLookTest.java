package app.unichat.service;

import app.unichat.api.Appearance;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The look the core gives each window: the person's choices, told to every window once after a change. */
class WindowLookTest {
    @TempDir
    Path dir;
    private final ToldService svc = new ToldService();
    private final ManualLater later = new ManualLater();
    private final Preferences before = Core.preferences();

    private WindowViews views() {
        Core.use(new MemoryPreferences(dir));
        return WindowViews.start(svc, WindowStates.inMemory(), later, Clock.system(ZoneId.systemDefault()));
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        Core.use(before);
        svc.stop();
    }

    @Test
    void theLookIsThePreferences() {
        WindowViews views = views();
        Preferences p = Core.preferences();
        p.setTheme(Preferences.Theme.DARK);
        p.setAccent("#E5484D");
        p.setFontScale(1.25);
        p.setHighContrast(Preferences.Mode.ON);
        p.setReduceMotion(Preferences.Mode.OFF);
        p.setStrongFocus(true);
        p.setWideSpacing(true);
        p.setReadableFont(true);
        p.setCompactList(true);
        p.setShowNetworkBadges(false);
        p.setAlwaysShowMessageActions(true);
        p.setSuggestStickers(false);
        Appearance.Look l = views.look("w").look();
        assertEquals(Preferences.Theme.DARK, l.theme());
        assertEquals("#E5484D", l.accent());
        assertEquals(1.25, l.textScale());
        assertEquals(Preferences.Mode.ON, l.highContrast());
        assertEquals(Preferences.Mode.OFF, l.reduceMotion());
        assertTrue(l.strongFocus() && l.wideSpacing() && l.readableFont() && l.compactList() && !l.networkBadges() && l.alwaysShowActions());
        assertFalse(l.suggestStickers(), "whether stickers are offered above the box: the window shows them or not");
        assertEquals(I18n.locale().getLanguage(), l.language(), "the language in use, never auto");
    }

    @Test
    void aChangeReachesEveryWindowOnce() {
        WindowViews views = views();
        List<String> heard = new CopyOnWriteArrayList<>();
        views.look("one").onChanged(l -> heard.add("one " + l.theme()));
        views.look("two").onChanged(l -> heard.add("two " + l.theme()));
        Core.preferences().setTheme(Preferences.Theme.LIGHT);
        Core.preferences().setCompactList(true);
        assertEquals(List.of(), heard, "told after the pause, not at once");
        later.runDue(100);
        assertEquals(List.of("one LIGHT", "two LIGHT"), heard.stream().sorted().toList());
        views.look("two").onChanged(null);
        heard.clear();
        Core.preferences().setTheme(Preferences.Theme.SYSTEM);
        later.runDue(100);
        assertEquals(List.of("one SYSTEM"), heard);
    }

    /** A preference the look doesn't show (the sync writing one, a cache's size) is no new look: the window isn't told. */
    @Test
    void aChangeThatLeavesTheLookAsItWasIsNotTold() {
        WindowViews views = views();
        List<Appearance.Look> heard = new CopyOnWriteArrayList<>();
        views.look("w").onChanged(heard::add);
        Core.preferences().setTheme(Preferences.Theme.DARK);
        later.runDue(100);
        assertEquals(1, heard.size(), "a new look is told");
        Core.preferences().setMediaCacheMb(321);
        Core.preferences().setNotificationPreview(false);
        later.runDue(100);
        Core.preferences().setTheme(Preferences.Theme.DARK);
        later.runDue(100);
        assertEquals(1, heard.size(), "nothing the look shows changed: " + heard);
        Core.preferences().setCompactList(true);
        later.runDue(100);
        assertEquals(2, heard.size(), "and the next real change is told");
        assertTrue(heard.getLast().compactList());
    }

    /**
     * The first preference written after a window began listening, one the look doesn't show (auto-save naming a folder),
     * was told as a new look (nothing told before to compare with) and the Java window drew itself whole: CaptureUiTest's
     * row drawn again under its pointer on CI. Compared with the look as it began listening, it isn't.
     */
    @Test
    void theFirstChangeAfterListeningThatLeavesTheLookAsItWasIsNotTold() {
        WindowViews views = views();
        List<Appearance.Look> heard = new CopyOnWriteArrayList<>();
        views.look("w").onChanged(heard::add);
        Core.preferences().setMediaCacheMb(321);
        later.runDue(100);
        assertEquals(List.of(), heard, "nothing the look shows changed");
        Core.preferences().setCompactList(!Core.preferences().compactList());
        later.runDue(100);
        assertEquals(1, heard.size(), "and the first real change is told");
    }

    /** Settings adopted from another computer (the cloud replaces them all at once) are a new look too. */
    @Test
    void aSettingFromAnotherComputerIsANewLook() {
        Settings settings = Settings.get();
        Core.use(settings);
        java.util.Map<String, String> was = settings.portable();
        WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), later, Clock.system(ZoneId.systemDefault()));
        List<Appearance.Look> heard = new CopyOnWriteArrayList<>();
        views.look("w").onChanged(heard::add);
        try {
            java.util.Map<String, String> remote = new java.util.LinkedHashMap<>(was);
            remote.put("ui.theme", "LIGHT");
            remote.put("ui.accent", "#12A594");
            settings.replacePortable(remote, k -> false);
            later.runDue(100);
            assertEquals(1, heard.size());
            assertEquals(Preferences.Theme.LIGHT, heard.getFirst().theme());
            assertEquals("#12A594", heard.getFirst().accent());
        } finally {
            views.look("w").onChanged(null);
            settings.replacePortable(was, k -> false);
        }
    }
}
