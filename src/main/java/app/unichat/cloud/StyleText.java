package app.unichat.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;

import java.nio.file.Path;
import java.util.Map;

/**
 * What the AI learned of how the person writes ({@code writing-style.md}) as one entry of the AI's part ({@link EntriesPart}):
 * the later change wins, and one made before a session's first round counts. Its past versions and the corrections it
 * learned from travel beside it ({@link CloudInputs.Kept#ai}).
 */
final class StyleText {
    private StyleText() {}

    static final String TAG = "w";
    private static final String TEXT = "text";
    static final String FILE = "writing-style.md";

    static EntryFamily family(Path file) {
        return EntryFamily.whole(TAG, () -> {
            String text = Cloud.read(file);
            return text.isEmpty() ? Map.of() : Map.of(TEXT, TextNode.valueOf(text));
        }, changes -> {
            JsonNode v = changes.get(TEXT);
            String now = v == null ? "" : v.asText();
            if (now.equals(Cloud.read(file))) return false;
            Cloud.write(file, now);
            return true;
        });
    }

    /** The merge's text as a file of before holds it. */
    static Map<String, String> whole(Map<String, JsonNode> live) {
        JsonNode v = Stamps.own(live, TAG).get(TEXT);
        return v == null ? Map.of() : Map.of(FILE, v.asText());
    }

    /** A file of before's text, as its entry. */
    static Map<String, JsonNode> of(Bundle old) {
        String text = old.settings().getOrDefault(FILE, "");
        return text.isEmpty() ? Map.of() : Map.of(Stamps.key(TAG, TEXT), TextNode.valueOf(text));
    }
}
