package app.unichat.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every value a sign-in sent (a code, a cookie, a token), hidden wherever the bridge's words repeat it: a bridge quotes
 * the value it refuses, and its words are shown to a window.
 */
final class SentValues {
    private final Set<String> sent = ConcurrentHashMap.newKeySet();

    /** Keeps {@code values}; one shorter than 3 characters isn't kept: it would hide pieces of ordinary words. */
    void add(Collection<String> values) {
        values.stream().filter(v -> v.length() >= 3).forEach(sent::add);
    }

    /**
     * {@code said} with every value kept hidden, as sent, without its quotes and escaped as in JSON: the longest first,
     * so a value inside another (Instagram's user id in its session) never leaves the rest of the longer one readable.
     */
    String hide(String said) {
        List<String> forms = new ArrayList<>();
        for (String v : sent) {
            String bare = v.length() > 2 && v.startsWith("\"") && v.endsWith("\"") ? v.substring(1, v.length() - 1) : v;
            for (String f : List.of(v, bare, escaped(v), escaped(bare))) if (f.length() >= 3) forms.add(f);
        }
        forms.sort(Comparator.comparingInt(String::length).reversed());
        String out = said;
        for (String f : forms) out = out.replace(f, "…");
        return out;
    }

    private static String escaped(String v) {
        return v.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
