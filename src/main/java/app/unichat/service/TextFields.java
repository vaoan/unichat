package app.unichat.service;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/** Reading a file's map of texts kept by this computer: what isn't text is left out (a file damaged or from before). */
final class TextFields {
    private TextFields() { }

    /** {@code n}'s fields that are text into {@code to}, in their order ({@code empty}: "" too); anything else is left out. */
    static void into(JsonNode n, Map<String, String> to, boolean empty) {
        n.properties().forEach(e -> {
            JsonNode v = e.getValue();
            if (v.isTextual() && (empty || !v.asText().isEmpty())) to.put(e.getKey(), v.asText());
        });
    }
}
