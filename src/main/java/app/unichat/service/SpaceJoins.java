package app.unichat.service;

import app.unichat.support.I18n;

/**
 * Joining a channel of a server you aren't in, from a window's list: said as it starts, opened in that window once the
 * bridge has it, and only said joined if that takes longer than {@link #WAIT_MS} (it shows up in the list then, never
 * opened by surprise). One join at a time in each window.
 */
final class SpaceJoins {
    /** How long a joined channel may take to arrive before it's no longer opened. */
    static final long WAIT_MS = 30_000;

    private final WindowViews views;

    SpaceJoins(WindowViews views) {
        this.views = views;
    }

    /** {@code window} joins channel {@code id}, called {@code name}. */
    void join(String window, String id, String name) {
        ChatOpening opening = views.opening();
        // Waited for before the join (it may answer at once) and before it's said (whoever hears it may end the wait).
        if (!opening.startJoin(window, id, WAIT_MS, I18n.t("spaces.joined", name))) return;
        views.toasts().tell(window, I18n.t("spaces.joining", name));
        var _ = views.service().joinChat(id).whenComplete((v, err) -> {
            if (err == null) {
                views.listChanges().soon();
                return;
            }
            opening.dropWaiting(window, id);
            views.toasts().tell(window, I18n.t("spaces.joinFailed", name));
        });
    }
}
