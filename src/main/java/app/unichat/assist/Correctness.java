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
    public static final String RULES = String.join(" ", // joined at run time: one copy, not inlined in every prompt's class
            "Correct writing always wins over how they usually type: accents and the marks of their language (in Spanish á é í ó ú ü ñ"
                    + " and the opening ¿ ¡), spelling, words written together or apart as they should be (\"denuevo\" is \"de nuevo\"),"
                    + " the punctuation a sentence needs, agreement, and a capital letter at the start of a sentence where the language"
                    + " uses one.",
            "Typing mistakes are never their style, however often they make them.",
            "Their voice stays: their words, their slang, their tone and how informal they are, emojis, how they laugh (\"XD\","
                    + " \"jajaja\"), mixing languages, and short messages.",
            "Their style never overrides this.");

    /** Words that say something is left out or rarely there: "sin", "omite", "drops", "rarely"… */
    private static final String MISSING = "(?:sin|no usa|no pone|omite|olvida|quita|faltan?|rara vez|casi nunca|nunca"
            + "|without|omits?|omitted|drops?|dropped|skips?|skipped|forgets?|leaves out|missing|rarely|never|no)";
    /** Before a bare word, what makes it a manner, not a lack: "en", "in", "de las", "the". Fixed lengths, and only looked at where the word can start: linear. */
    private static final String MANNER = "(?<!\\ben |\\bin |\\bde las |\\bthe |\\btodo en )";
    /** After a bare word, where it ends: the line, a pause, or another lack ("ni puntos", "except names"), or names, which always take one. */
    private static final String BARE = "\\s*(?:$|[,.;:(])| ni\\b| nor\\b| or\\b| salvo\\b| except\\b"
            + "| en (?:los )?nombres| (?:for|in|on) names";
    /** What correct writing needs: accents, opening signs, capitals, apostrophes, punctuation. */
    private static final String NEEDED = "(?:tildes?|acentos?|acent[uú]|accents?|diacritics?|signos? de (?:apertura|interrogaci"
            + "|pregunta|puntuaci)|[¿¡](?![\\p{L}\\p{N}])|may[uú]scula(?:s? al| inicial)?(?!s)|capital letters? (?:at|to start)"
            + "|capitals at|apostrophes?|ap[oó]strofes?|comas|commas|(?<!\\p{L})h(?!\\p{L})"
            // A bare "capitals" or "punctuation" left out is a mistake; one with what it's for ("para gritar") or how
            // ("grita en MAYÚSCULAS", "abusa de las mayúsculas") is voice.
            + "|(?=[mc])" + MANNER + "(?:may[uú]sculas?|capital letters?|capitals)(?=" + BARE + ")"
            + "|(?=p)" + MANNER + "(?:punctuation|puntuaci[oó]n)(?=" + BARE + "| at all| alguna))";
    /**
     * Up to three short words between them (a sign is never swallowed as a gap: it may be the one named). Every run is
     * bounded and possessive, so a match tried from each char of a long line (a run of "¡" in a hand-edited file) reads
     * a few dozen chars at most: linear in the line.
     */
    private static final String NEAR = "[^\\p{L}¿¡]{1,8}+(?:\\p{L}{1,40}+[^\\p{L}¿¡]{1,8}+){0,3}?";

    /**
     * A line that keeps a mistake as a trait, in English or Spanish (the file is in the person's language): typos,
     * misspellings, accents, ¿¡, capitals, apostrophes or punctuation left out, words fused or split wrongly. Only
     * naming a capital, an accent or a sign isn't one ("MAYÚSCULAS para enfatizar", "«¡Epa!»", "el acento paisa").
     */
    private static final Pattern MISTAKE = Pattern.compile("typo|misspel|errata|errores? (?:de )?(?:tipeo|tecleo|dedo|ortograf)"
            + "|faltas? de ortograf|ortograf[ií]a (?:relajada|descuidada|libre|informal|floja)|(?:loose|sloppy|careless|casual) spelling"
            + "|spelling (?:mistakes?|errors?)|grammar (?:mistakes?|errors?)|errores? gramatical"
            + "|fused|run together|jun?tas? (?:las )?palabras|palabras (?:pegadas|juntas|unidas|fusionadas)|no separa|separa mal"
            + "|split wrong|confunde (?:la )?\\p{L} (?:y|con) "
            + "|lower ?-?case|min[uú]scula|capitaliz\\p{L}*\\s+(?:the first|sentences|anything)|\\bi instead of I\\b"
            + "|\\b" + MISSING + NEAR + NEEDED
            + "|" + NEEDED + NEAR + "(?:dropped|omitted|omitid|missing|skipped|left out|ausentes|olvidad)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

    private Correctness() {}

    /** Whether {@code line} keeps a mistake as a trait. */
    static boolean keepsAMistake(CharSequence line) {
        return MISTAKE.matcher(line).find();
    }

    /**
     * {@code style} without the lines that keep a mistake as a trait (bullets, numbered lines or prose alike; headings
     * stay); the rest as written. Empty when nothing but headings is left.
     */
    public static String voiceOnly(@Nullable String style) {
        if (style == null) return "";
        StringBuilder out = new StringBuilder();
        boolean kept = false;
        for (String line : style.strip().split("\n", -1)) {
            String l = line.strip();
            boolean heading = l.isEmpty() || l.startsWith("#");
            if (!heading && keepsAMistake(l)) continue;
            kept |= !heading;
            out.append(line).append('\n');
        }
        return kept ? out.toString().strip() : "";
    }
}
