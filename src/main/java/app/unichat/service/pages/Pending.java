package app.unichat.service.pages;

import app.unichat.support.I18n;

/**
 * A page still drawn by the Java window itself, listed in its place while it moves to the core (this phase's tasks
 * replace each with its own class; none is left when they're done).
 */
record Pending(String id, String titleKey) implements PageMaker {
    @Override public boolean listed() { return true; }

    @Override public Drawn draw(Context c) { return new Form(id, I18n.t(titleKey)).done(); }
}
