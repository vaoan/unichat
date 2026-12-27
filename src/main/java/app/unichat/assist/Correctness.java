package app.unichat.assist;

import org.jspecify.annotations.Nullable;

import java.util.regex.Pattern;

/**
 * Correct writing, which how a person usually types never overrides: what every prompt that writes for them asks
 * (fixes, drafts, rewrites), and what of a learned style is only their voice. The person writes fast; a style learned
 * from their messages once kept "typos, dropped accents, fused words" as traits and made fixes worse. Pure.
 */
public final class Correctness {
    /** What is always corrected and what of their voice always stays: the same words in every prompt. */
    public static final String RULES = "Correct writing always wins over how they usually type: accents and the marks of their "
            + "language (in Spanish á é í ó ú ü ñ and the opening ¿ ¡), spelling, words written together or apart as they should "
            + "be (\"denuevo\" is \"de nuevo\"), the punctuation a sentence needs, agreement, and a capital letter at the start of a "
            + "sentence where the language uses one. Typing mistakes are never their style, however often they make them. Their "
            + "voice stays: their words, their slang, their tone and how informal they are, emojis, how they laugh (\"XD\", "
            + "\"jajaja\"), mixing languages, and short messages. Their style never overrides this.";

    /**
     * A bullet that keeps a mistake as a trait, in English or Spanish (the file is in the person's language): typos,
     * misspellings, accents or ¿¡ dropped, words fused, no capitals. Whole bullets go: one that names a mistake carries
     * its examples ("denuevo"), which the AI would copy.
     */
    private static final Pattern MISTAKE = Pattern.compile("typo|misspel|spelling|ortograf|errat|error|mistake|accent|acento|tilde"
            + "|diacrit|(sin|no usa|omite|olvida|quita|drops?|dropped|omits?|omitted|skips?|without|no)\\W{1,4}[¿¡]"
            + "|[¿¡][^\\n]{0,30}(dropp|omit|skipp|missing|left out|rara vez|nunca|casi no)"
            + "|fused|run together|pegad|fusionad|palabras (juntas|unidas)|lower ?-?case|min[uú]scul|no capital"
            + "|without capital|capitaliz|may[uú]scul|grammar|gram[aá]tic|punctuation missing|no punctuation|sin puntuaci",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private Correctness() {}

    /** {@code style} without the bullets that keep a mistake as a trait; the rest as written. Empty when no bullet is left. */
    public static String voiceOnly(@Nullable String style) {
        if (style == null) return "";
        StringBuilder out = new StringBuilder();
        boolean kept = false;
        boolean dropped = false;
        for (String line : style.strip().split("\n", -1)) {
            String l = line.strip();
            boolean bullet = l.startsWith("- ") || l.startsWith("* ");
            if (bullet && MISTAKE.matcher(l).find()) {
                dropped = true;
                continue;
            }
            kept |= bullet;
            out.append(line).append('\n');
        }
        return dropped && !kept ? "" : out.toString().strip();
    }
}
