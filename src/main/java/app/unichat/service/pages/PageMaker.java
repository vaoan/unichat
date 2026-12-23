package app.unichat.service.pages;

/** One settings page: its id, its title's key, whether the list shows it, and the page drawn now. */
public interface PageMaker {
    String id();

    String titleKey();

    /** Whether the pages' list shows it (a page reached only from another, as "recover", doesn't). */
    boolean listed();

    Drawn draw(Context c);
}
