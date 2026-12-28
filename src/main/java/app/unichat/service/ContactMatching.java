package app.unichat.service;

import app.unichat.model.Contact;
import app.unichat.support.Folding;

import java.util.ArrayList;
import java.util.List;

/** New chat's rules about what is typed: which contacts it finds, how the bridge's join them, and a typed identifier. */
final class ContactMatching {
    private ContactMatching() {}

    /**
     * The contacts {@code q} finds by a part of their name, a username or a number, ignoring case and accents (and a
     * number's spaces and signs). It was exact where the network searches, and case-sensitive on usernames.
     */
    static List<Contact> matching(List<Contact> all, String q) {
        String n = Folding.fold(q);
        String digits = q.replaceAll("\\D", "");
        return all.stream().filter(c -> Folding.fold(c.name()).contains(n)
                || c.identifiers().stream().anyMatch(i -> Folding.fold(i).contains(n)
                        || (digits.length() >= 3 && i.replaceAll("\\D", "").contains(digits)))).toList();
    }

    /** {@code local} first, then what {@code found} adds, each contact once. */
    static List<Contact> merged(List<Contact> local, List<Contact> found) {
        List<Contact> out = new ArrayList<>(local);
        for (Contact c : found) if (out.stream().noneMatch(o -> o.id().equals(c.id()))) out.add(c);
        return out;
    }

    /** What the bridge gets for a typed phone/@user: no spaces, dashes, dots or parentheses around digits. */
    static String normalizeIdentifier(String q) {
        String t = q.strip();
        return t.startsWith("@") ? t : t.replaceAll("[\\s()\\-.]", "");
    }

    /** A phone number or an @username: offer to write to it even if it's not in the list. */
    static boolean looksLikeIdentifier(String q) {
        String digits = q.replaceAll("[\\s()\\-.]", "");
        return digits.matches("\\+?\\d{7,15}") || q.matches("@[\\p{L}\\p{N}_.]{3,}");
    }

    /** What tells {@code c} apart in its row: its first identifier, a number without its {@code tel:}. */
    static String detail(Contact c) {
        return c.identifiers().isEmpty() ? "" : c.identifiers().get(0).replaceFirst("^tel:", "");
    }
}
