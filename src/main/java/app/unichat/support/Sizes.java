package app.unichat.support;

import java.util.Locale;

/** A size in bytes as people read it ("1.5 MB"). */
public final class Sizes {
    private Sizes() { }

    /** "512 B", "3 KB", "1.5 MB", "2.5 GB"; empty for nothing. */
    public static String text(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.ROOT, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.ROOT, "%.1f MB", mb);
        return String.format(Locale.ROOT, "%.1f GB", mb / 1024.0);
    }
}
