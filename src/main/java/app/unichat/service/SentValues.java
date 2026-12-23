package app.unichat.service;

import java.util.Collection;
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

    /** {@code said} with every value kept hidden. */
    String hide(String said) {
        String out = said;
        for (String v : sent) out = out.replace(v, "…");
        return out;
    }
}
