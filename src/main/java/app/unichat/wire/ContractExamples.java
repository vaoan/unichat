package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * An example of each value the contract defines, made from its schema: a window can draw a screen from it with no core
 * running. Every required field is filled, optional ones are left null; a value that holds itself stops at null.
 */
final class ContractExamples {
    private static final JsonNodeFactory NODES = new ObjectMapper().getNodeFactory();

    private ContractExamples() {}

    static JsonNode of(JsonNode schema, JsonNode defs) {
        return value(schema, defs, new HashSet<>());
    }

    private static JsonNode value(JsonNode s, JsonNode defs, Set<String> making) {
        if (s.has("$ref")) {
            String name = s.get("$ref").asText().substring("#/$defs/".length());
            if (!making.add(name)) return NODES.nullNode();
            try {
                return value(defs.path(name), defs, making);
            } finally {
                making.remove(name);
            }
        }
        if (s.has("const")) return s.get("const");
        if (s.has("enum")) return s.get("enum").get(0);
        if (s.has("oneOf")) return s.get("oneOf").isEmpty() ? NODES.nullNode() : value(s.get("oneOf").get(0), defs, making);
        if (s.has("anyOf")) return value(s.get("anyOf").get(0), defs, making);
        if (s.has("x-role")) return NODES.objectNode().put("ref", "r1");
        JsonNode type = s.path("type");
        String t = type.isArray() ? type.get(0).asText() : type.asText("");
        return switch (t) {
            case "boolean" -> NODES.booleanNode(false);
            case "integer" -> NODES.numberNode(0);
            case "number" -> NODES.numberNode(0.0);
            case "string" -> NODES.textNode(text(s));
            case "null" -> NODES.nullNode();
            case "array" -> NODES.arrayNode();
            case "object" -> object(s, defs, making);
            default -> NODES.nullNode();
        };
    }

    private static String text(JsonNode s) {
        if (s.path("x-handle").asBoolean()) return "f1";
        return switch (s.path("format").asText("")) {
            case "date-time" -> "2026-12-21T12:00:00Z";
            case "date" -> "2026-12-21";
            case "duration" -> "PT1S";
            default -> "text";
        };
    }

    private static JsonNode object(JsonNode s, JsonNode defs, Set<String> making) {
        ObjectNode o = NODES.objectNode();
        Set<String> required = new HashSet<>();
        for (JsonNode r : s.path("required")) required.add(r.asText());
        for (Map.Entry<String, JsonNode> prop : s.path("properties").properties()) {
            if ("@type".equals(prop.getKey())) {
                o.set("@type", prop.getValue().get("const")); // a kind of a family says which, as Jackson writes it
                continue;
            }
            o.set(prop.getKey(), required.contains(prop.getKey()) ? value(prop.getValue(), defs, making) : NODES.nullNode());
        }
        return o;
    }
}
