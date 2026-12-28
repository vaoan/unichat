package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Text folded for comparing: lower case, without accents ("Mamá" and "mama" alike). The one folding of the core: the
 * chat list's search, the emoji search and how alike a draft and what was sent are all fold the same way.
 */
public final class Folding {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+"); // lesson-ok: accent-fold (the one place)

    private Folding() {}

    /** {@code s} lower case and without its accents; "" for null. */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "folds text to compare or search it; nothing is allowed or refused by it")
    public static String fold(@Nullable String s) {
        if (s == null) return "";
        return MARKS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("").toLowerCase(Locale.ROOT);
    }
}
