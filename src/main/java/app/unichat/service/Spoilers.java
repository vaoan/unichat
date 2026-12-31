package app.unichat.service;

import app.unichat.api.MessageTree.Block;
import app.unichat.api.MessageTree.Bullets;
import app.unichat.api.MessageTree.Cell;
import app.unichat.api.MessageTree.Item;
import app.unichat.api.MessageTree.Part;
import app.unichat.api.MessageTree.Spoiler;
import app.unichat.api.MessageTree.Table;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A message's spoilers the person asked to see, given as what they hide in their place. Each spoiler of a message is
 * known by its place in the message as written: the n-th met reading it, the ones a spoiler hides counted right after it,
 * so revealing one never renumbers another. A window counts only the veils it's given ({@link #at}). Pure, tested.
 */
final class Spoilers {
    private Spoilers() {}

    /** {@code parts} with each spoiler whose place is in {@code shown} given as what it hides. */
    static List<Part> revealed(List<Part> parts, Set<Integer> shown) {
        return shown.isEmpty() ? parts : new Walk(shown).parts(parts);
    }

    /**
     * The place, as written, of the {@code veil}-th veil (from 0) a window is given for {@code parts} with {@code shown}
     * revealed; -1 when there's no such veil.
     */
    static int at(List<Part> parts, Set<Integer> shown, int veil) {
        Count c = new Count(shown, veil);
        c.parts(parts);
        return c.found();
    }

    /** Rebuilds the tree, each spoiler numbered as met. */
    private static final class Walk {
        private final Set<Integer> shown;
        private int next;

        Walk(Set<Integer> shown) { this.shown = shown; }

        List<Part> parts(List<Part> in) {
            List<Part> out = new ArrayList<>(in.size());
            for (Part p : in) {
                if (p instanceof Spoiler s) {
                    boolean open = shown.contains(next++);
                    List<Part> hidden = parts(s.hidden()); // numbers what it hides, revealed or not
                    if (open) out.addAll(hidden);
                    else out.add(new Spoiler(s.veil(), hidden));
                } else {
                    out.add(part(p));
                }
            }
            return List.copyOf(out);
        }

        private Part part(Part p) {
            return switch (p) {
                case Block b -> new Block(b.kind(), b.color(), parts(b.parts()));
                case Bullets l -> new Bullets(l.numbered(), l.items().stream().map(i -> new Item(parts(i.parts()))).toList());
                case Table t -> new Table(t.rows().stream().map(r -> new app.unichat.api.MessageTree.Row(
                        r.cells().stream().map(c -> new Cell(c.head(), parts(c.parts()))).toList())).toList());
                default -> p;
            };
        }
    }

    /** Walks the tree as {@link Walk} numbers it, counting the veils a window is given. */
    private static final class Count {
        private final Set<Integer> shown;
        private final int wanted;
        private int next;
        private int veils;
        private int found = -1;

        Count(Set<Integer> shown, int wanted) {
            this.shown = shown;
            this.wanted = wanted;
        }

        void parts(List<Part> in) { parts(in, true); }

        int found() { return found; }

        /** {@code given}: whether the window is given these parts (none behind a veil). */
        private void parts(List<Part> in, boolean given) {
            for (Part p : in) {
                switch (p) {
                    case Spoiler s -> {
                        int place = next++;
                        boolean open = shown.contains(place);
                        if (given && !open && veils++ == wanted) found = place;
                        parts(s.hidden(), given && open); // numbered either way, as Walk does
                    }
                    case Block b -> parts(b.parts(), given);
                    case Bullets l -> l.items().forEach(i -> parts(i.parts(), given));
                    case Table t -> t.rows().forEach(r -> r.cells().forEach(c -> parts(c.parts(), given)));
                    default -> { /* no spoiler in it */ }
                }
            }
        }
    }
}
