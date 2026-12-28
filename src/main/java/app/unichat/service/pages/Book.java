package app.unichat.service.pages;

import app.unichat.api.SignIns;
import java.util.List;
import java.util.Set;

/** The settings pages in order, by id: the first is what a window shows for a page it doesn't name or that isn't one. */
public final class Book {
    /** The accounts' page: the first, the one Ajustes opens on by itself ({@code show("")}). */
    public static final String ACCOUNTS = "accounts";

    /** Pages reached from another, shown as the first until theirs is here: signing in is phase 7's. */
    private static final Set<String> LATER = Set.of(SignIns.PAGE);

    private final List<PageMaker> makers;

    public Book(List<PageMaker> makers) {
        if (makers.isEmpty()) throw new IllegalArgumentException("a book of no pages");
        this.makers = List.copyOf(makers);
    }

    /** Every page of Ajustes, in the order the Java window has always had them. */
    public static Book standard() {
        return new Book(List.of(
                new AccountsPage(),
                new ProfilePage(),
                new AppearancePage(),
                new AccessibilityPage(),
                new NotificationsPage(),
                new PrivacyPage(),
                new NetworksPage(),
                new CloudPage(),
                new SpeechPage(),
                new AiPage(),
                new GifsPage(),
                new ShortcutsPage(),
                new AboutPage(),
                new RecoverPage(),
                new ChatOptionsPage()));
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
