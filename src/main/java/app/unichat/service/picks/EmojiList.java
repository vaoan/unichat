package app.unichat.service.picks;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Unicode's emoji by group ({@code emoji.group.<key>}), from {@code emoji/emoji.txt} (made by native/emoji-list.py):
 * Emoji 15.0, what macOS 13.3 and Windows 11 draw, without the skin-tone variants; and the usual quick reactions.
 */
public final class EmojiList {
    /** The quick reactions until there's history of one's own. */
    public static final List<String> QUICK = List.of("❤️", "👍", "😂", "😮", "😢", "🙏");
    private static final Map<String, List<String>> GROUPS = load();
    private static final List<String> ALL = GROUPS.values().stream().flatMap(List::stream).toList();

    private EmojiList() {}

    /** The groups, by their text's key, in the picker's order. */
    public static Map<String, List<String>> groups() { return GROUPS; }

    /** Every emoji, in the picker's order. */
    public static List<String> all() { return ALL; }

    private static Map<String, List<String>> load() {
        Map<String, List<String>> out = new LinkedHashMap<>();
        try (InputStream in = EmojiList.class.getResourceAsStream("/app/unichat/emoji/emoji.txt")) {
            if (in == null) throw new IllegalStateException("emoji list missing");
            for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                int tab = line.indexOf('\t');
                if (tab > 0) out.put("emoji.group." + line.substring(0, tab), List.of(line.substring(tab + 1).strip().split(" ")));
            }
        } catch (IOException e) {
            throw new IllegalStateException("emoji list missing", e);
        }
        return java.util.Collections.unmodifiableMap(out);
    }
}
