package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** How one definition changed between two contracts, in the terms that break a window: what it reads or must send. */
final class ContractChanges {
    private ContractChanges() {}

    /** Adds to {@code out} each change of definition {@code name} from {@code before} to {@code after} that breaks a window. */
    static void def(String name, JsonNode before, JsonNode after, List<String> out) {
        if (before.has("enum")) {
            for (JsonNode v : before.get("enum")) if (!contains(after.path("enum"), v)) out.add(name + " lost the value " + v.asText());
            return;
        }
        if (before.has("oneOf")) {
            for (JsonNode k : before.get("oneOf")) if (!contains(after.path("oneOf"), k)) out.add(name + " lost the kind " + k.path("$ref").asText());
            return;
        }
        Set<String> wasRequired = names(before.path("required"));
        Set<String> isRequired = names(after.path("required"));
        for (Map.Entry<String, JsonNode> prop : before.path("properties").properties()) {
            JsonNode now = after.path("properties").path(prop.getKey());
            if (now.isMissingNode()) out.add(name + "." + prop.getKey() + " removed");
            else if (!same(prop.getValue(), now)) out.add(name + "." + prop.getKey() + " changed type");
        }
        for (String r : isRequired) {
            if (!wasRequired.contains(r)) out.add(name + "." + r + " is now required");
        }
    }

    /** Two schemas alike, leaving out what's only documentation ({@code x-name}). */
    static boolean same(JsonNode a, JsonNode b) {
        return strip(a).equals(strip(b));
    }

    static boolean sameParams(JsonNode a, JsonNode b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) if (!same(a.get(i), b.get(i))) return false;
        return true;
    }

    private static JsonNode strip(JsonNode n) {
        if (!n.isObject()) return n;
        com.fasterxml.jackson.databind.node.ObjectNode copy = n.deepCopy();
        copy.remove("x-name");
        return copy;
    }

    private static boolean contains(JsonNode array, JsonNode v) {
        for (JsonNode x : array) if (x.equals(v)) return true;
        return false;
    }

    private static Set<String> names(JsonNode array) {
        Set<String> out = new HashSet<>();
        for (JsonNode x : array) out.add(x.asText());
        return out;
    }
}
