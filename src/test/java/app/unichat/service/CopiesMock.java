package app.unichat.service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The demo with its favourites' own copies as the core keeps them ({@link KeptCopies}): every favourite has its copy
 * but the {@link #missing} ones (saved on another computer, not come yet), and copies that come are told once.
 */
public class CopiesMock extends MockChatService implements KeptCopies {
    /** The favourites whose own copy isn't here. */
    public volatile Set<String> missing = Set.of();
    private final List<Runnable> heard = new CopyOnWriteArrayList<>();

    @Override public boolean hasCopy(String url) { return !missing.contains(url); }

    /** As the real one: who hears the copies is told once for the round. */
    @Override public void copiesArrived(Set<String> names) { heard.forEach(Runnable::run); }

    @Override public void addCopiesListener(Runnable r) { heard.add(r); }

    @Override public void removeCopiesListener(Runnable r) { heard.remove(r); }
}
