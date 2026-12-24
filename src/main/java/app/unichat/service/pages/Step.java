package app.unichat.service.pages;

/**
 * A screen a page goes to and comes back from (asking twice, the vault's, a code, choosing a folder): the window's own,
 * kept in the core so a reload or another kind of window comes back to it.
 */
@SuppressWarnings("PMD.ImplicitFunctionalInterface") // a step has defaults besides; never a lambda
public interface Step {
    /** The step as it is now. */
    Drawn draw(Context c);

    /** The back button: the page again, unless the step goes back somewhere of its own. */
    default void back(Steps steps, String pageId) { steps.end(pageId); }

    /** Clears whatever secret it holds; called once it ends. */
    default void wipe() { /* holds none */ }
}
