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
        values.stream().filter(v -> v.length() >= 3).forEach(v -> {
            sent.add(v);
            sent.add(decoded(v)); // as a bridge decodes a cookie before it quotes it
        });
    }

    /** {@code v} with each {@code %XX} decoded, as Go's {@code url.PathUnescape} does ({@code +} stays); as it is if it can't be. */
    static String decoded(String v) {
        if (v.indexOf('%') < 0) return v;
        StringBuilder out = new StringBuilder();
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream(); // a run of %XX, one UTF-8 text
        int i = 0;
        while (i < v.length()) {
            char c = v.charAt(i);
            if (c != '%') {
                out.append(bytes.toString(java.nio.charset.StandardCharsets.UTF_8)).append(c);
                bytes.reset();
                i++;
                continue;
            }
            int hi = i + 2 < v.length() ? Character.digit(v.charAt(i + 1), 16) : -1;
            int lo = hi < 0 ? -1 : Character.digit(v.charAt(i + 2), 16);
            if (lo < 0) return v; // not something Go decodes: the bridge quotes it as sent
            bytes.write(hi * 16 + lo);
            i += 3;
        }
        return out.append(bytes.toString(java.nio.charset.StandardCharsets.UTF_8)).toString();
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
