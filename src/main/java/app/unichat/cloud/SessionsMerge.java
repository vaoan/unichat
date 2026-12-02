package app.unichat.cloud;

import app.unichat.cloud.SessionsPart.Entry;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * How the sessions part's entries for one key meet, from any number of computers in any order, always to the same
 * result. What a key holds is the latest removal seen ({@link Entry#removed}) and every live entry signed in after it
 * ({@code since} later) that no other beats both ways (signed in no earlier, and renewed no earlier): what the key shows
 * is the most recently renewed of those (the later {@code at}, then the greater values' hash), or the removal when none is
 * left. One entry per key would lose a sign-in a later removal makes the one to show (the cycle: a renewal beats an
 * older sign-in by {@code at}, the older sign-in beats a removal, the removal beats the renewal). Pure.
 */
final class SessionsMerge {
    private SessionsMerge() {}

    /** Shown first: the later {@code at}, then the greater values' hash, then the later sign-in. */
    private static final Comparator<Entry> SHOWN = Comparator.<Entry, Instant>comparing(e -> e.session().at())
        .thenComparing(e -> e.session().valuesHash())
        .thenComparing(Entry::since)
        .reversed();

    /** Per key, all both sides hold, met as {@link SessionsMerge} says; keys only one side has are kept. */
    static Map<String, Entry> merge(Map<String, Entry> mine, Map<String, Entry> theirs) {
        Map<String, Entry> out = new TreeMap<>(mine);
        theirs.forEach((k, t) -> out.merge(k, t, SessionsMerge::meet));
        return out;
    }

    /** Two entries of one key met. */
    static Entry meet(Entry a, Entry b) {
        Instant removed = later(a.removed(), b.removed());
        Set<Entry> lives = new LinkedHashSet<>(lives(a));
        lives.addAll(lives(b));
        return of(a.session(), removed, lives);
    }

    /** {@code e}, signed in since {@code since} (the same values read elsewhere earlier): met again, as it then stands. */
    static Entry since(Entry e, Instant since) {
        List<Entry> lives = new ArrayList<>(lives(e));
        lives.set(0, new Entry(e.session(), since));
        return of(e.session(), e.removed(), lives);
    }

    /** The live entries {@code e} holds, the one it shows first (each alone, signed in since its own {@code since}). */
    static List<Entry> lives(Entry e) {
        if (e.session().gone()) return List.of();
        List<Entry> out = new ArrayList<>();
        out.add(new Entry(e.session(), e.since()));
        out.addAll(e.others());
        return out;
    }

    /**
     * The key as it stands: the live entries signed in after {@code removed}, none beaten both ways by another, the one
     * shown first; or the removal, when none is left. {@code any} gives the key's bridge and account.
     */
    private static Entry of(SharedSession any, @Nullable Instant removed, Iterable<Entry> lives) {
        List<Entry> after = new ArrayList<>();
        for (Entry l : lives) if (removed == null || l.since().isAfter(removed)) after.add(l);
        List<Entry> kept = after.stream().distinct().filter(l -> after.stream().noneMatch(o -> !o.equals(l) && beats(o, l)))
            .sorted(SHOWN).toList();
        if (kept.isEmpty()) {
            Instant at = Objects.requireNonNull(removed, "a key holds a live entry or a removal");
            return new Entry(SharedSession.gone(any.bridge(), any.account(), at), at, at, List.of());
        }
        Entry first = kept.getFirst();
        return new Entry(first.session(), first.since(), removed, kept.subList(1, kept.size()));
    }

    /** {@code o} beats {@code l} both ways: signed in no earlier, and shown no later. */
    private static boolean beats(Entry o, Entry l) {
        return !o.since().isBefore(l.since()) && SHOWN.compare(o, l) <= 0;
    }

    private static @Nullable Instant later(@Nullable Instant a, @Nullable Instant b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.isAfter(b) ? a : b;
    }
}
