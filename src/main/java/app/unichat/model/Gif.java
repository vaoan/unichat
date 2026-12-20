package app.unichat.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

/**
 * One GIF result: a small preview for the grid, and the file to send (mp4 when the provider has it, else the GIF;
 * {@code mp4Url} null when it hasn't).
 */
public record Gif(String provider, String id, String title, String previewUrl, @Nullable String mp4Url, String gifUrl, int width,
                  int height) {
    /** As a library item: the mp4 when there is one (smaller, accepted by every bridge), with its preview and title. */
    public MediaLibrary.Item item() {
        ObjectNode info = JsonNodeFactory.instance.objectNode().put("preview", previewUrl).put("title", title);
        return new MediaLibrary.Item(MediaLibrary.Kind.GIF, mp4Url != null ? mp4Url : gifUrl, mp4Url != null ? "video/mp4" : "image/gif",
                width, height, info);
    }

    /** The image to show for a library GIF: its saved preview, else the file itself (null when there's neither). */
    public static @Nullable String preview(MediaLibrary.Item i) {
        JsonNode info = i.info();
        JsonNode p = info == null ? null : info.path("preview");
        String saved = p == null || p.isMissingNode() || p.isNull() || p.asText().isEmpty() ? null : p.asText();
        return saved != null ? saved : "video/mp4".equals(i.mime()) ? null : i.url();
    }
}
