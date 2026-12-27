package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.support.I18n;
import app.unichat.support.Processes;
import app.unichat.support.Speech;
import app.unichat.support.SystemLook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Apariencia and Accesibilidad, as the core draws them for any window. */
class AppearancePagesTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final String language = I18n.locale().getLanguage();

    @BeforeEach
    void prefs() { Core.use(new MemoryPreferences(dir)); }

    @AfterEach
    void back() {
        Core.use(before);
        I18n.use(language);
        SystemLook.probe(cmd -> Processes.capture(cmd, 3).out());
    }

    @Test
    void appearanceHasTheJavaWindowsRowsAndChoices() {
        Drawn d = new AppearancePage().draw(Contexts.plain());
        List<String> ids = d.page().groups().stream().flatMap(g -> g.items().stream()).map(Item::id).toList();
        assertEquals(List.of("appearance.language", "appearance.theme", "appearance.accent", "appearance.textSize", "appearance.compact",
                "appearance.badges", "appearance.enterSends", "appearance.suggestStickers", "appearance.forwardWho",
                "appearance.forwardWhere", "appearance.forwardWhen"), ids);
        List<Option> accents = d.item("appearance.accent").options();
        assertEquals(9, accents.size());
        assertEquals("#E5484D", accents.get(5).color());
        assertEquals(I18n.t("settings.appearance.accentColor", I18n.t("settings.appearance.accent.red")), accents.get(5).a11y());
        assertEquals(Kind.SLIDER, d.item("appearance.textSize").kind());
        assertEquals(Preferences.MIN_FONT_SCALE, d.item("appearance.textSize").range().min());
        d.set("appearance.accent", "#E5484D");
        d.set("appearance.theme", "DARK");
        d.set("appearance.textSize", "1.25");
        assertEquals("#E5484D", Core.preferences().accent());
        assertEquals(Preferences.Theme.DARK, Core.preferences().theme());
        assertEquals(1.25, Core.preferences().fontScale());
    }

    @Test
    void aLanguageChosenIsTheCoresAtOnce() {
        new AppearancePage().draw(Contexts.plain()).set("appearance.language", "en");
        assertEquals("en", I18n.locale().getLanguage());
        assertEquals("en", Core.preferences().language());
        assertEquals("Appearance", new AppearancePage().draw(Contexts.plain()).page().title());
    }

    @Test
    void accessibilitySaysTheSystemsState() {
        SystemLook.probe(app.unichat.support.SystemLookAnswers::yes);
        Item contrast = new AccessibilityPage().draw(Contexts.plain()).item("a11y.contrast");
        assertTrue(contrast.help().contains(I18n.t("settings.option.systemOn")), contrast.help());
        assertEquals(List.of("SYSTEM", "ON", "OFF"), contrast.options().stream().map(Option::id).toList());
    }

    @Test
    void testingTheVoiceSpeaksInTheCore() throws Exception {
        List<String> said = new ArrayList<>();
        Speech.speakWith(said::add);
        try {
            new AccessibilityPage().draw(Contexts.plain()).press("a11y.testVoice", "").get();
        } finally {
            Speech.systemVoice();
        }
        assertEquals(List.of(I18n.t("settings.a11y.testVoiceSample")), said);
    }

    @Test
    void bothTextSizesAreTheSameSetting() {
        new AccessibilityPage().draw(Contexts.plain()).set("a11y.textSize", "1.4");
        assertEquals("1.4", new AppearancePage().draw(Contexts.plain()).item("appearance.textSize").value());
    }

    @Test
    void theirKeysAreWrittenAsTheCoresTableWritesThem() {
        String zoom = Core.keys().table().stream().filter(r -> r.what().equals(I18n.t("settings.shortcuts.zoom"))).findFirst()
                .orElseThrow().keys();
        assertEquals(I18n.t("settings.appearance.textSizeHelp", zoom), new AppearancePage().draw(Contexts.plain()).item("appearance.textSize").help());
        assertEquals(I18n.t("settings.a11y.textSizeHelp", zoom), new AccessibilityPage().draw(Contexts.plain()).item("a11y.textSize").help());
        Core.preferences().setSendOnEnter(false);
        String sends = Core.keys().keysOf(app.unichat.api.KeyAction.SEND); // with Enter's setting off: the key that sends
        Core.preferences().setSendOnEnter(true);
        assertEquals(I18n.t("settings.appearance.enterSendsHelp", sends),
                new AppearancePage().draw(Contexts.plain()).item("appearance.enterSends").help(), "the same while it's on");
    }

    /** The pages read the keys of the core in use, as the command bar does, never the Java table's own. */
    @Test
    void theirKeysAreTheCoreInUsesKeys() {
        app.unichat.api.Keys real = Core.keys();
        app.unichat.api.Keys other = (app.unichat.api.Keys) java.lang.reflect.Proxy.newProxyInstance(app.unichat.api.Keys.class.getClassLoader(), // NOPMD: UseProperClassLoader, where its interface is
                new Class<?>[] {app.unichat.api.Keys.class}, (p, m, a) -> switch (m.getName()) {
                    case "zoomKeys" -> "Z1";
                    case "sendsWithoutEnter" -> "S1";
                    default -> m.invoke(real, a);
                });
        Core.use(other);
        try {
            assertEquals(I18n.t("settings.appearance.textSizeHelp", "Z1"), new AppearancePage().draw(Contexts.plain()).item("appearance.textSize").help());
            assertEquals(I18n.t("settings.a11y.textSizeHelp", "Z1"), new AccessibilityPage().draw(Contexts.plain()).item("a11y.textSize").help());
            assertEquals(I18n.t("settings.appearance.enterSendsHelp", "S1"), new AppearancePage().draw(Contexts.plain()).item("appearance.enterSends").help());
        } finally {
            Core.use(real);
        }
    }
}
