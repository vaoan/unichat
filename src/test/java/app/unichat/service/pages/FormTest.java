package app.unichat.service.pages;

import app.unichat.api.SettingsPages;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Range;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a page's form takes from a window, and what it refuses without writing anything. */
class FormTest {
    private final List<String> applied = new ArrayList<>();

    private Drawn drawn() {
        Form f = new Form("p", "Page");
        f.group("Group");
        f.toggle("t", "Toggle", "", true, v -> applied.add("t=" + v));
        f.choice("c", "Choice", "", List.of(new Option("a", "A", "A", ""), new Option("b", "B", "B", "")), "a",
                v -> applied.add("c=" + v));
        f.slider("s", "Slider", "", new Range(0.85, 1.6, 0.05), 1.0, v -> applied.add("s=" + v));
        f.field("f", "Field", "", "", "", v -> applied.add("f=" + v));
        f.area("a", "Area", "", "", "", v -> applied.add("a=" + v));
        f.button("b", "Button", Tone.PLAIN, () -> {
            applied.add("b");
            return CompletableFuture.completedFuture("");
        });
        f.menu("m", "Menu", List.of(new Option("x", "X", "X", "")), o -> {
            applied.add("m=" + o);
            return CompletableFuture.completedFuture("copied " + o);
        });
        f.toggle("d", "Desktop", "Its help.", false, v -> applied.add("d=" + v));
        f.desktopOnly();
        return f.done();
    }

    private void refused(org.junit.jupiter.api.function.Executable r) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, r);
        assertEquals(I18n.t("settings.refused"), e.getMessage());
    }

    @Test
    void eachKindTakesOnlyItsValues() {
        Drawn d = drawn();
        refused(() -> d.set("t", "yes"));
        refused(() -> d.set("c", "z"));
        refused(() -> d.set("s", "9"));
        refused(() -> d.set("s", "not a number"));
        refused(() -> d.set("b", "anything"));
        refused(() -> d.set("f", "x".repeat(1025)));
        refused(() -> d.set("a", "x".repeat(32769)));
        refused(() -> d.press("t", "").get());
        refused(() -> d.press("m", "nope").get());
        assertEquals(List.of(), applied, "nothing refused is written");
        d.set("t", "false");
        d.set("c", "b");
        d.set("f", "x".repeat(1024));
        assertEquals(List.of("t=false", "c=b", "f=" + "x".repeat(1024)), applied);
    }

    @Test
    void aValueOutsideWhatTheItemTakesIsRefused() {
        Drawn d = drawn();
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> d.set("unknown", "1"));
        assertEquals(I18n.t("settings.gone"), e.getMessage());
        assertThrows(IllegalStateException.class, () -> d.press("unknown", ""));
        assertEquals(List.of(), applied);
    }

    @Test
    void aSliderIsRoundedToItsStep() {
        drawn().set("s", "1.234");
        assertEquals(List.of("s=1.25"), applied);
    }

    @Test
    void aButtonAndAMenuRunAndAnswerTheClipboardsText() throws Exception {
        Drawn d = drawn();
        assertEquals("", d.press("b", "").get());
        assertEquals("copied x", d.press("m", "x").get());
        assertEquals(List.of("b", "m=x"), applied);
    }

    @Test
    void aDesktopOnlyItemSaysSoAndStillSets() {
        Drawn d = drawn();
        Item item = d.item("d");
        assertTrue(item.help().startsWith("Its help."), item.help());
        assertTrue(item.help().endsWith(I18n.t("settings.desktopOnly")), item.help());
        d.set("d", "true");
        assertEquals(List.of("d=true"), applied);
    }

    @Test
    void aDisabledItemIsGone() {
        Form f = new Form("p", "Page");
        f.group("Group");
        f.button("b", "Button", Tone.PLAIN, () -> CompletableFuture.completedFuture(""));
        f.disabled();
        Drawn d = f.done();
        assertFalse(d.item("b").enabled());
        assertThrows(IllegalStateException.class, () -> d.press("b", ""));
    }

    @Test
    void theItemsKeepTheirOrderAndKinds() {
        SettingsPages.Page page = drawn().page();
        assertEquals("p", page.id());
        assertEquals(List.of("t", "c", "s", "f", "a", "b", "m", "d"),
                page.groups().getFirst().items().stream().map(Item::id).toList());
        assertEquals(SettingsPages.Kind.SLIDER, page.groups().getFirst().items().get(2).kind());
    }

    /** What only shows: a line in its tone, keys, a link, progress (unknown while null), an avatar; none takes a set. */
    @Test
    void whatOnlyShowsCarriesItsValueAndTakesNothing() {
        Form f = new Form("p", "Page");
        f.group("Group", "Its help.");
        f.text("Careful", Tone.WARNING);
        f.keys("Ctrl+K", "Search");
        f.link("l", "Site", "https://example.org");
        f.progress("g", "Going", 0.5);
        f.progress("u", "Unknown", null);
        f.avatar("v", "You", "AB", "#123456");
        f.a11y("Your picture");
        f.section("Below");
        SettingsPages.Page page = f.done().page();
        SettingsPages.Group g = page.groups().getFirst();
        assertEquals("Its help.", g.help());
        assertEquals(List.of(Kind.TEXT, Kind.KEYS, Kind.LINK, Kind.PROGRESS, Kind.PROGRESS, Kind.AVATAR),
                g.items().stream().map(Item::kind).toList());
        assertEquals(Tone.WARNING, g.items().get(0).tone());
        assertEquals("Ctrl+K", g.items().get(1).value());
        assertEquals("https://example.org", g.items().get(2).detail());
        assertEquals("0.5", g.items().get(3).value());
        assertEquals("", g.items().get(4).value(), "unknown");
        assertEquals("Your picture", g.items().get(5).a11y());
        assertTrue(page.groups().get(1).section());
        Drawn d = f.done();
        assertThrows(IllegalArgumentException.class, () -> d.set("l", "x"), "a link takes nothing");
        assertThrows(IllegalStateException.class, () -> d.set("nowhere", "x"));
    }

    /** A secret's text never comes back: the core says only whether it holds what was typed. */
    @Test
    void aSecretSaysOnlyWhetherItIsHeld() {
        Form f = new Form("p", "Page");
        f.secret("held", "Key", "", "", true, v -> { });
        f.secret("none", "Key", "", "", false, v -> { });
        Drawn d = f.done();
        assertEquals(SettingsPages.HELD, d.item("held").value());
        assertEquals("", d.item("none").value());
    }

    /** A link is only ever a web address, whoever wrote it (a window opens it as given): anything else is only its words. */
    @Test
    void aLinkIsOnlyAWebAddress() {
        Form f = new Form("p", "Page");
        List<String> bad = List.of("javascript:alert(1)", "file:///etc/passwd", "smb://host/share", "https://", "ftp://example.org", "not a uri");
        for (int i = 0; i < bad.size(); i++) f.link("l" + i, "Site", bad.get(i)).a11y("Site " + i);
        Drawn d = f.done();
        for (int i = 0; i < bad.size(); i++) {
            assertEquals(Kind.TEXT, d.item("l" + i).kind(), bad.get(i));
            assertEquals("", d.item("l" + i).detail(), "nothing to open");
            assertEquals("Site " + i, d.item("l" + i).a11y());
        }
    }

    @Test
    void aStepHasABackButton() {
        assertEquals(I18n.t("common.back"), new Form("p", "Step").back().done().page().back());
        assertEquals("", new Form("p", "Page").done().page().back());
    }

    @Test
    void aCodeOffersItsThreeWaysToKeepItAndTakesNothingBack() {
        Drawn d = new Form("p", "Page").code("k", "Code", "Keep it.", "AAAA-BBBB", "The file AAAA-BBBB").done();
        Item code = d.item("k");
        assertEquals(Kind.CODE, code.kind());
        assertEquals("AAAA-BBBB", code.value());
        assertEquals("The file AAAA-BBBB", code.detail(), "what is saved and printed");
        assertEquals(List.of("copy", "save", "print"), code.options().stream().map(Option::id).toList());
        assertEquals(I18n.t("settings.vault.code.fileName"), code.options().get(1).a11y(), "the file's name");
        refused(() -> d.set("k", "x"));
        refused(() -> d.press("k", "copy"));
    }
}
