package app.unichat.service;

import java.util.Set;

/**
 * The favourites' own copies as the core keeps them ({@code matrix.SavedMedia}): the core's own wiring between the cloud,
 * the service and the picks, never on a window's role (no window says a copy came, nor needs to hear it: its picks do).
 */
public interface KeptCopies {
    /** Whether {@code url}'s favourite has its own copy here, as last seen (no file read). */
    boolean hasCopy(String url);

    /**
     * These copies (their files' names, {@code matrix.FavouriteCopies}) came from another computer in one round: they're
     * drawn and sent from them now, and who hears the copies is told once.
     */
    void copiesArrived(Set<String> names);

    /** {@code r} hears, once a round, that favourites got their copy (saved here, found at start, come from elsewhere). */
    void addCopiesListener(Runnable r);

    void removeCopiesListener(Runnable r);

    /** Whether {@code svc} has {@code url}'s copy; a service that keeps none has everything it shows. */
    static boolean has(ChatService svc, String url) {
        return !(svc instanceof KeptCopies k) || k.hasCopy(url);
    }
}
