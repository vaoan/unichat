package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Page;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * A page as drawn now, with what applies each item that takes a value and what runs each one pressed: what a window sends
 * is checked against it, so an item no longer there, or off, is gone and a value it doesn't take is refused.
 */
public record Drawn(Page page, Map<String, Consumer<String>> setters,
                    Map<String, Function<String, CompletableFuture<String>>> pressers) {
    /** The item {@code id} on the page; gone when it isn't there. */
    public Item item(String id) {
        Item found = find(id);
        if (found == null) throw gone();
        return found;
    }

    /** Whether the page has item {@code id} now. */
    public boolean has(String id) { return find(id) != null; }

    /** Applies {@code value} to item {@code id}, as {@link app.unichat.api.SettingsPages#set} says. */
    public void set(String id, String value) {
        Item it = item(id);
        if (!it.enabled()) throw gone();
        Consumer<String> setter = setters.get(id);
        if (setter == null) throw refused();
        setter.accept(value);
    }

    /** Presses item {@code id} with {@code option}, as {@link app.unichat.api.SettingsPages#press} says. */
    public CompletableFuture<String> press(String id, String option) {
        Item it = item(id);
        if (!it.enabled()) throw gone();
        Function<String, CompletableFuture<String>> presser = pressers.get(id);
        if (presser == null) throw refused();
        return presser.apply(option);
    }

    private @Nullable Item find(String id) {
        for (Group g : page.groups()) {
            for (Item i : g.items()) if (i.id().equals(id)) return i;
        }
        return null;
    }

    /** An item not on the page, or off. */
    public static IllegalStateException gone() { return new IllegalStateException(I18n.t("settings.gone")); }

    /** A value or a press the item doesn't take. */
    public static IllegalArgumentException refused() { return new IllegalArgumentException(I18n.t("settings.refused")); }
}
