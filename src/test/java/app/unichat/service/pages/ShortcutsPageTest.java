package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.support.I18n;
import app.unichat.support.KeyNames;
import app.unichat.support.Os;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Atajos, as the core draws it for any window: the keys named as this computer names them. */
class ShortcutsPageTest {
    private static List<Item> rows() {
        return new ShortcutsPage().draw(Contexts.plain()).page().groups().stream().flatMap(g -> g.items().stream()).toList();
    }

    @Test
    void theTableIsTheKeysAndWhatTheyDo() {
        List<Item> rows = rows();
        assertTrue(rows.stream().allMatch(i -> i.kind() == Kind.KEYS));
        assertEquals(KeyNames.key("K"), rows.getFirst().value());
        assertEquals(I18n.t("settings.shortcuts.searchChats"), rows.getFirst().label());
        assertTrue(rows.stream().anyMatch(i -> i.value().equals(KeyNames.zoomKeys())));
        assertEquals(21 + (Os.mac() ? 1 : 0), rows.size(), "the Mac's one more: bringing Unichat to the front");
        assertEquals(rows.size(), rows.stream().map(Item::id).distinct().count(), "each row its own id");
    }

    @Test
    void nothingThereTakesASet() {
        Drawn d = new ShortcutsPage().draw(Contexts.plain());
        String first = d.page().groups().getFirst().items().getFirst().id();
        assertThrows(IllegalArgumentException.class, () -> d.set(first, "x"));
    }
}
