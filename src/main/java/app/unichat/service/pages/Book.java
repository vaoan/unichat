package app.unichat.service.pages;

import java.util.List;
import java.util.Set;

/** The settings pages in order, by id: the first is what a window shows for a page it doesn't name or that isn't one. */
public final class Book {
    /** Pages reached from another, shown as the first until theirs is here: signing in is phase 7's. */
    private static final Set<String> LATER = Set.of("addAccount");

    private final List<PageMaker> makers;

    public Book(List<PageMaker> makers) {
        if (makers.isEmpty()) throw new IllegalArgumentException("a book of no pages");
        this.makers = List.copyOf(makers);
    }

    /** Every page of Ajustes, in the order the Java window has always had them. */
    public static Book standard() {
        return new Book(List.of(
                new Pending("accounts", "settings.nav.accounts"),
                new Pending("profile", "settings.nav.profile"),
                new Pending("appearance", "settings.nav.appearance"),
                new Pending("accessibility", "settings.nav.accessibility"),
                new NotificationsPage(),
                new Pending("privacy", "settings.nav.privacy"),
                new Pending("networks", "settings.nav.networks"),
                new Pending("cloud", "settings.nav.cloud"),
                new Pending("speech", "settings.nav.speech"),
                new Pending("ai", "settings.nav.ai"),
                new Pending("gifs", "settings.nav.gifs"),
                new ShortcutsPage(),
                new Pending("about", "settings.nav.about")));
    }

    /** The pages the list shows, in order. */
    public List<PageMaker> listed() {
        return makers.stream().filter(PageMaker::listed).toList();
    }

    /** Page {@code id}, or the first for one that isn't a page. */
    public PageMaker page(String id) {
        for (PageMaker m : makers) if (m.id().equals(id)) return m;
        return makers.getFirst();
    }

    /** Whether a window may be shown {@code id}. */
    public boolean knows(String id) {
        return LATER.contains(id) || makers.stream().anyMatch(m -> m.id().equals(id));
    }
}
