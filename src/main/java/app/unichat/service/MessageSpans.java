package app.unichat.service;

import app.unichat.support.Urls;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A plain message's own formatting, as every window shows it: web addresses, bold, italic and inline code
 * (Markdown-style), and whether it is only a few emoji (shown big, without a bubble). Pure, tested.
 */
public final class MessageSpans {
    private MessageSpans() {}

    /** What a piece of the text is. */
    public enum Kind { TEXT, BOLD, ITALIC, CODE, LINK }

    /** A piece of the text, as written. */
    public record Span(Kind kind, String text) {}

    private static final Pattern ADDRESS = Pattern.compile(Urls.ADDRESS);
    private static final Pattern TOKEN = Pattern.compile(
            "(?<link>" + Urls.ADDRESS + ")"
                    + "|`(?<code>[^`\\n]+)`"
                    + "|\\*\\*(?<bold>[^*\\n]+)\\*\\*"
                    + "|(?<![\\w*])\\*(?<ital>[^*\\n]+)\\*(?![\\w*])"
                    + "|(?<![\\w_])_(?<ital2>[^_\\n]+)_(?![\\w_])");

    /** {@code s} in its pieces, in order. */
    public static List<Span> tokenize(String s) {
        List<Span> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        Matcher m = TOKEN.matcher(s);
        int pos = 0;
        while (m.find()) {
            if (m.start() > pos) out.add(new Span(Kind.TEXT, s.substring(pos, m.start())));
            if (m.group("link") != null) out.add(new Span(Kind.LINK, m.group("link")));
            else if (m.group("code") != null) out.add(new Span(Kind.CODE, m.group("code")));
            else if (m.group("bold") != null) out.add(new Span(Kind.BOLD, m.group("bold")));
            else if (m.group("ital") != null) out.add(new Span(Kind.ITALIC, m.group("ital")));
            else out.add(new Span(Kind.ITALIC, m.group("ital2")));
            pos = m.end();
        }
        if (pos < s.length()) out.add(new Span(Kind.TEXT, s.substring(pos)));
        return out;
    }

    /** True if the text is only 1–3 emoji (rendered big, without a bubble, like Beeper). */
    public static boolean isJumboEmoji(String s) {
        if (s == null) return false;
        String t = s.strip();
        if (t.isEmpty() || t.length() > 24) return false;
        int count = 0;
        int i = 0;
        while (i < t.length()) {
            int cp = t.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0x200D || cp == 0xFE0F || (cp >= 0x1F3FB && cp <= 0x1F3FF) || Character.isWhitespace(cp)) continue;
            int type = Character.getType(cp);
            boolean emoji = type == Character.OTHER_SYMBOL || (cp >= 0x1F000 && cp <= 0x1FAFF) || (cp >= 0x2600 && cp <= 0x27BF);
            if (!emoji) return false;
            count++;
        }
        return count >= 1 && count <= 3;
    }

    /** Plain text, with its web addresses apart. */
    public static List<Span> addressSpans(String s) {
        List<Span> out = new ArrayList<>();
        Matcher m = ADDRESS.matcher(s);
        int pos = 0;
        while (m.find()) {
            if (m.start() > pos) out.add(new Span(Kind.TEXT, s.substring(pos, m.start())));
            out.add(new Span(Kind.LINK, m.group()));
            pos = m.end();
        }
        if (pos < s.length()) out.add(new Span(Kind.TEXT, s.substring(pos)));
        return out;
    }

    /** The web addresses written out in plain text, as they lead (a bare {@code www.} to its https page). */
    public static List<String> addresses(String s) {
        return s == null ? List.of() : addressSpans(s).stream().filter(x -> x.kind() == Kind.LINK).map(x -> Urls.href(x.text())).toList();
    }
}
