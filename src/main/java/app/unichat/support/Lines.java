package app.unichat.support;

/** Text strangers wrote, as one line of one's own: a name in a forward's note or in a chat's copy of its texts. */
public final class Lines {
    private Lines() {}

    /**
     * {@code s} on one line: line ends, controls and the marks that turn text around become a space. Joiners stay, or
     * an emoji made of several (a family, a flag) would fall apart.
     */
    public static String one(String s) {
        return s.replaceAll("[\\p{Cc}\\u2028\\u2029\\u202A-\\u202E\\u2066-\\u2069]+", " ").strip();
    }

    /**
     * {@code s} at most {@code max} UTF-16 characters (with "…" when cut), cut between whole characters as seen (a flag,
     * an emoji with its skin tone, a letter with its accent), or, when one of those alone is longer, between code points:
     * never half of a surrogate pair.
     */
    public static String cut(String s, int max) {
        if (s.length() <= max) return s;
        java.text.BreakIterator chars = java.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT);
        chars.setText(s);
        int end = chars.isBoundary(max) ? max : chars.preceding(max);
        if (end <= 0) end = Character.isLowSurrogate(s.charAt(max)) ? max - 1 : max;
        return s.substring(0, end) + "…";
    }
}
