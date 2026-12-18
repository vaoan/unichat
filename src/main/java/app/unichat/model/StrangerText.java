package app.unichat.model;

/**
 * What a stranger writes, cleaned of what breaks how it's drawn (Animals Veterinaria's promotions came with Windows line
 * ends, and each {@code \r} was one more line in the chat list's one-line row). Every kind of line end becomes {@code \n};
 * invisible controls go, tabs and line ends aside; marks that turn text around go ("factura" + U+202E + "fdp.exe" shows as
 * a PDF); a letter keeps at most {@value #MARKS} marks stacked on it (dozens overflow the rows above and below). Real
 * writing stays as it is: accents, Vietnamese, Hindi, Arabic and Hebrew with their marks and LRM/RLM, emoji sequences
 * (ZWJ, skin tones, keycaps, flags' tags). Pure.
 */
public final class StrangerText {
    /** The most marks a letter keeps: Vietnamese stacks two, Hebrew with its points three. */
    static final int MARKS = 4;

    private StrangerText() {}

    public static String clean(String s) {
        if (clean(s, 0)) return s;
        StringBuilder out = new StringBuilder(s.length());
        int marks = 0;
        int i = 0;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\r') {
                if (i < s.length() && s.charAt(i) == '\n') i++;
                cp = '\n';
            } else if (cp == 0x85 || cp == 0x2028 || cp == 0x2029) {
                cp = '\n';
            }
            if (dropped(cp)) continue;
            if (isMark(cp)) {
                if (++marks > MARKS) continue;
            } else {
                marks = 0;
            }
            out.appendCodePoint(cp);
        }
        return out.toString();
    }

    /** True when there's nothing to change from {@code from} on: most texts, given back as they are. */
    private static boolean clean(String s, int from) {
        int marks = 0;
        int i = from;
        while (i < s.length()) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\r' || cp == 0x85 || cp == 0x2028 || cp == 0x2029 || dropped(cp)) return false;
            if (isMark(cp)) {
                if (++marks > MARKS) return false;
            } else {
                marks = 0;
            }
        }
        return true;
    }

    private static boolean dropped(int cp) {
        if (cp == '\n' || cp == '\t') return false;
        return Character.isISOControl(cp) || (cp >= 0x202A && cp <= 0x202E) || (cp >= 0x2066 && cp <= 0x2069);
    }

    private static boolean isMark(int cp) {
        int type = Character.getType(cp);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK;
    }
}
