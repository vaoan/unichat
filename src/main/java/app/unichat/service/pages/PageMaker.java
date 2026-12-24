package app.unichat.service.pages;

/** One settings page: its id, its title's key, whether the list shows it, and the page drawn now. */
public interface PageMaker {
    String id();

    String titleKey();

    /** Whether the pages' list shows it (a page reached only from another, as "recover", doesn't). */
    boolean listed();

    Drawn draw(Context c);

    /** Whether it draws the cloud as it goes: the core hears the cloud only while some window shows such a page. */
    default boolean followsCloud() { return false; }

    /** The page its back button goes to, a page reached from another ("recover" from Cuentas); "" for one with none. */
    default String backTo() { return ""; }

    /** {@code window} shows another page now, or none: what it left waiting there stops (a sign-in in the browser). */
    default void left(String window) {
        // Most pages leave nothing waiting.
    }
}
