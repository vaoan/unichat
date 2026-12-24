package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Item;
import app.unichat.assist.StyleLearner;
import app.unichat.assist.WritingStyle;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Escribir con IA's "what it learned last": what changed, undoing it, the corrections still waiting. */
class LearnedGroupTest {
    private final WritingStyle style = WritingStyle.get();

    @BeforeEach
    void empty() {
        style.forget();
        Core.use(style);
    }

    @AfterEach
    void forget() { style.forget(); }

    private static Drawn drawn() {
        Form f = new Form("ai", "AI");
        new LearnedGroup().add(f);
        return f.done();
    }

    private static List<String> lines(Drawn d) {
        return d.page().groups().stream().flatMap(g -> g.items().stream()).map(Item::label).toList();
    }

    @Test
    void showsTheLastChangeAndUndoesIt() throws Exception {
        style.save("- frases cortas\n- ríe con jajaja");
        style.addCorrection("jajaja", "hahaha");
        new StyleLearner(style, p -> "- frases cortas\n- ríe con hahaha").learn("!c", List.of());
        style.addCorrection("nos vemos mañana", "nos vemos");

        Drawn d = drawn();
        assertEquals(I18n.t("settings.ai.lastLearned"), d.page().groups().getFirst().title());
        List<String> shown = lines(d);
        assertTrue(d.item("learned.when").label().startsWith(I18n.t("settings.ai.lastLearnedWhen", "", "").substring(0, 4)), shown.toString());
        assertEquals(I18n.t("settings.ai.lastAdded") + "\n• ríe con hahaha", d.item("learned.added").label());
        assertEquals(I18n.t("settings.ai.lastRemoved") + "\n• ríe con jajaja", d.item("learned.removed").label());
        assertEquals(I18n.n("settings.ai.pending", 1), d.item("learned.pending").label());
        assertEquals(I18n.t("settings.ai.pendingHelp"), d.item("learned.pending").help());
        assertTrue(d.item("learned.undo").enabled());

        d.press("learned.undo", "").get();
        assertEquals("- frases cortas\n- ríe con jajaja", style.text());
        Drawn after = drawn();
        assertEquals(I18n.t("settings.ai.lastLearnedNone"), after.item("learned.when").label());
        assertFalse(after.has("learned.added"));
        assertFalse(after.item("learned.undo").enabled(), "nothing more to undo");
    }

    @Test
    void forgettingEmptiesTheSection() throws Exception {
        style.addCorrection("a", "b");
        new StyleLearner(style, p -> "- tutea").learn("!c", List.of());
        AiPage page = new AiPage();
        page.draw(Contexts.plain()).press("ai.forget", "").get();
        Drawn d = page.draw(Contexts.plain());
        assertEquals("", d.item("ai.learned").value());
        assertEquals(I18n.t("settings.ai.lastLearnedNone"), d.item("learned.when").label());
        assertEquals(I18n.n("settings.ai.pending", 0), d.item("learned.pending").label());
        assertFalse(d.item("learned.undo").enabled());
    }

    @Test
    void whatIsLearnedIsEditedByHand() {
        new AiPage().draw(Contexts.plain()).set("ai.learned", "- writes short");
        assertEquals("- writes short", style.text());
    }
}
