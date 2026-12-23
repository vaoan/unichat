package app.unichat.service.pages;

import app.unichat.api.AiPreferences;
import app.unichat.api.Core;
import app.unichat.api.FixMode;
import app.unichat.api.ReadyTone;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.service.FakeAi;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Escribir con IA, as the core draws it for any window. */
class AiPageTest {
    @TempDir
    Path home;
    private final AiPreferences before = Core.ai();
    private final String homeBefore = System.getProperty("user.home");
    private final FakeAi ai = new FakeAi();

    @BeforeEach
    void fakes() throws IOException {
        Core.use(ai);
        System.setProperty("user.home", home.toRealPath().toString());
    }

    @AfterEach
    void back() {
        Core.use(before);
        System.setProperty("user.home", homeBefore);
    }

    @Test
    void eachRowSetsTheAisPreference() {
        Drawn d = new AiPage().draw(Contexts.plain());
        d.set("ai.show", "false");
        d.set("ai.voiceNotes", "true");
        d.set("ai.learnStyle", "true");
        d.set("ai.fixMode", FixMode.BEFORE.name());
        d.set("ai.keepThread", "false");
        d.set("ai.instructions", "Be brief.");
        assertFalse(ai.enabled());
        assertTrue(ai.hearVoiceNotes() && ai.learnStyle());
        assertEquals(FixMode.BEFORE, ai.fixMode());
        assertFalse(ai.keepThread());
        assertEquals("Be brief.", ai.instructions());
        assertEquals(Kind.AREA, d.item("ai.instructions").kind());
        assertEquals(I18n.t("settings.ai.instructionsAccessible"), d.item("ai.instructions").a11y());
        assertEquals(List.of(FixMode.values()).stream().map(m -> I18n.t("settings.ai.fixMode." + m.name())).toList(),
                d.item("ai.fixMode").options().stream().map(Option::label).toList());
    }

    @Test
    void theProgramSaysWhetherItIsInstalled() {
        AiPage page = new AiPage();
        Drawn d = page.draw(Contexts.plain());
        assertEquals(List.of("Claude Code", "Codex"), d.item("ai.program").options().stream().map(Option::label).toList());
        assertEquals(I18n.t("settings.ai.installed"), d.item("ai.program").help());
        d.set("ai.program", "codex");
        assertEquals(I18n.t("settings.ai.notInstalled", "Codex"), page.draw(Contexts.plain()).item("ai.program").help());
    }

    @Test
    void theFolderIsChosenThroughTheStepAndRemoved() throws Exception {
        Path notes = Files.createDirectories(home.toRealPath().resolve("Notes"));
        Context c = Contexts.plain();
        AiPage page = new AiPage();
        assertEquals(I18n.t("settings.ai.none"), page.draw(c).item("ai.folder").value());
        assertFalse(page.draw(c).has("ai.folder.remove"));
        page.draw(c).press("ai.folder", "browse").get();
        Step step = Objects.requireNonNull(c.steps().step("ai"));
        step.draw(c).press(FolderStep.OPEN + "Notes", "").get();
        step.draw(c).press("folder.choose", "").get();
        assertEquals(notes, ai.folder());
        page.draw(c).press("ai.folder.remove", "").get();
        assertNull(ai.folder());
        page.draw(c).set("ai.folder", notes.toString()); // the Java window's own dialog
        assertEquals(notes, ai.folder());
    }

    @Test
    void aToneChosenIsPlayedAndTryItPlaysIt() throws Exception {
        Drawn d = new AiPage().draw(Contexts.plain());
        d.set("ai.readySound", ReadyTone.BELL.name());
        assertEquals(ReadyTone.BELL, ai.readyTone());
        assertEquals(1, ai.played());
        d.set("ai.readyVolume", "40");
        assertEquals(40, ai.readyVolume());
        assertEquals(2, ai.played(), "the new volume is heard");
        d.press("ai.tryIt", "").get();
        assertEquals(3, ai.played());
    }

    /** On the real settings: correcting what's sent is off unless chosen, answering the right message on unless turned off. */
    @Test
    void theRealSettingsStartOffAndOnAndAreChosenAmongThree() {
        app.unichat.CoreWiring.useTheRealCore(); // a field's Core.ai() is the last test's (they're set before RealCoreRoles)
        try {
            assertEquals(FixMode.OFF, Core.ai().fixMode(), "off unless chosen");
            assertTrue(Core.ai().keepThread(), "on unless turned off");
            Drawn d = new AiPage().draw(Contexts.plain());
            assertEquals("OFF", d.item("ai.fixMode").value());
            for (FixMode m : List.of(FixMode.BEFORE, FixMode.AFTER, FixMode.OFF)) {
                d.set("ai.fixMode", m.name());
                assertEquals(m, app.unichat.assist.AiSettings.fixMode());
            }
            d.set("ai.keepThread", "false");
            assertFalse(app.unichat.assist.AiSettings.keepThread());
        } finally {
            app.unichat.assist.AiSettings.setFixMode(FixMode.OFF);
            app.unichat.assist.AiSettings.setKeepThread(true);
        }
    }
}
