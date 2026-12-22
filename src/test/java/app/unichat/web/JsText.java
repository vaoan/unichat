package app.unichat.web;

import java.util.ArrayList;
import java.util.List;

/**
 * A script read as a test needs it: its code without comments, its string literals' text, and the static parts of
 * each {@code html`…`} template (its markup), with what's inside {@code ${…}} read as code again.
 */
record JsText(String code, List<String> strings, List<String> markup) {
    static JsText of(String source) {
        Reader r = new Reader(source);
        r.code(false);
        return new JsText(r.code.toString(), r.strings, r.markup);
    }

    private static final class Reader {
        private final String s;
        private int i;
        private final StringBuilder code = new StringBuilder(); // NOPMD: AvoidStringBufferField, what's read so far, given whole at the end
        private final List<String> strings = new ArrayList<>();
        private final List<String> markup = new ArrayList<>();

        Reader(String s) { this.s = s; }

        /** Reads code up to the end, or (inside {@code ${…}}) to the brace that closes it. */
        void code(boolean inside) {
            int depth = 0;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '/' && next('/')) {
                    lineComment();
                } else if (c == '/' && next('*')) {
                    int end = s.indexOf("*/", i + 2);
                    i = end < 0 ? s.length() : end + 2;
                } else if (c == '\'' || c == '"') {
                    strings.add(quoted(c));
                    code.append(c).append(c);
                } else if (c == '`') {
                    template(code.toString().endsWith("html"));
                    code.append("``");
                } else if (inside && c == '}' && depth == 0) {
                    i++;
                    return;
                } else {
                    if (inside && c == '{') depth++;
                    if (inside && c == '}') depth--;
                    code.append(c);
                    i++;
                }
            }
        }

        private void lineComment() {
            while (i < s.length() && s.charAt(i) != '\n') i++;
        }

        private boolean next(char c) { return i + 1 < s.length() && s.charAt(i + 1) == c; }

        private String quoted(char q) {
            StringBuilder out = new StringBuilder();
            for (i++; i < s.length() && s.charAt(i) != q; i++) {
                if (s.charAt(i) == '\\') i++;
                if (i < s.length()) out.append(s.charAt(i));
            }
            i++;
            return out.toString();
        }

        private void template(boolean html) {
            StringBuilder stat = new StringBuilder();
            i++;
            while (i < s.length() && s.charAt(i) != '`') {
                char c = s.charAt(i);
                if (c == '\\') {
                    stat.append(s, i, Math.min(i + 2, s.length()));
                    i += 2;
                } else if (c == '$' && next('{')) {
                    i += 2;
                    stat.append(' ');
                    code(true);
                } else {
                    stat.append(c);
                    i++;
                }
            }
            i++;
            if (html) markup.add(stat.toString());
            else strings.add(stat.toString());
        }
    }
}
