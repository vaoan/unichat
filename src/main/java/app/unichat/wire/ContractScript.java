package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Map;

/** The pieces of the web window's {@code contract.js}: a JSDoc type per value, a function per method form. */
final class ContractScript {
    private ContractScript() {}

    /** A JSDoc {@code @typedef} for definition {@code name}. */
    static String typedef(String name, JsonNode def) {
        String id = ident(name);
        StringBuilder out = new StringBuilder(128);
        if (def.has("enum")) {
            out.append("/** @typedef {");
            for (int i = 0; i < def.get("enum").size(); i++) out.append(i == 0 ? "" : "|").append('\'').append(def.get("enum").get(i).asText()).append('\'');
            return out.append("} ").append(id).append(" */\n").toString();
        }
        if (def.has("oneOf")) {
            out.append("/** @typedef {");
            for (int i = 0; i < def.get("oneOf").size(); i++) out.append(i == 0 ? "" : "|").append(type(def.get("oneOf").get(i)));
            if (def.get("oneOf").isEmpty()) out.append("Object");
            return out.append("} ").append(id).append(" */\n").toString();
        }
        out.append("/**\n * @typedef {Object} ").append(id).append('\n');
        for (Map.Entry<String, JsonNode> prop : def.path("properties").properties()) {
            if ("@type".equals(prop.getKey())) continue;
            out.append(" * @property {").append(type(prop.getValue())).append("} ").append(prop.getKey()).append('\n');
        }
        return out.append(" */\n").toString();
    }

    /** The JSDoc type of a schema. */
    static String type(JsonNode s) {
        if (s.has("$ref")) return ident(s.get("$ref").asText().substring("#/$defs/".length()));
        if (s.has("anyOf")) return type(s.get("anyOf").get(0)) + "|null";
        if (s.has("x-role")) return "{ref: string}";
        JsonNode t = s.path("type");
        if (t.isArray()) return base(s, t.get(0).asText()) + "|null";
        return base(s, t.asText(""));
    }

    private static String base(JsonNode s, String t) {
        return switch (t) {
            case "string" -> s.path("x-handle").asBoolean() ? "Handle" : "string";
            case "integer", "number" -> "number";
            case "boolean" -> "boolean";
            case "null" -> "null";
            case "array" -> "Array<" + type(s.path("items")) + ">";
            case "object" -> s.has("additionalProperties") && s.get("additionalProperties").isObject()
                    ? "Object<string, " + type(s.get("additionalProperties")) + ">" : "Object";
            default -> "*";
        };
    }

    /** The function for form {@code i} of {@code role.method}: {@code role_method}, with the arity when there are several. */
    static String function(String role, String method, JsonNode forms, int i, boolean handedOut) {
        JsonNode form = forms.get(i);
        String name = ident(role) + "_" + method + (forms.size() == 1 ? "" : "_" + form.path("params").size() + suffix(forms, i));
        StringBuilder params = new StringBuilder();
        StringBuilder values = new StringBuilder();
        StringBuilder doc = new StringBuilder("/**\n");
        if (handedOut) {
            params.append("ref");
            doc.append(" * @param {string} ref the handed-out ").append(role).append('\n');
        }
        for (JsonNode p : form.path("params")) {
            String n = safe(p.path("x-name").asText("arg"));
            if (!params.isEmpty()) params.append(", ");
            params.append(n);
            if (!values.isEmpty()) values.append(", ");
            values.append(n);
            doc.append(" * @param {").append(type(p)).append("} ").append(n).append('\n');
        }
        doc.append(" * @returns {Promise<").append(type(form.path("result"))).append(">}\n */\n");
        String target = handedOut ? "ref" : "'" + role + "'";
        String args = "[" + values + "]";
        return doc + "export function " + name + "(" + params + ") { return call(" + target + ", '" + method + "', " + args
                + ", " + form.path("types") + "); }\n";
    }

    /** Among several forms of the same arity, which one this is ({@code _b}, {@code _c}…); nothing for the first. */
    private static String suffix(JsonNode forms, int i) {
        int arity = forms.get(i).path("params").size();
        int before = 0;
        for (int k = 0; k < i; k++) if (forms.get(k).path("params").size() == arity) before++;
        return before == 0 ? "" : "_" + (char) ('a' + before);
    }

    /** JavaScript's reserved words and the two a module may not bind, as a Java parameter may be named. */
    private static final java.util.Set<String> RESERVED = java.util.Set.of("arguments", "await", "break", "case", "catch",
            "class", "const", "continue", "debugger", "default", "delete", "do", "else", "enum", "eval", "export", "extends",
            "false", "finally", "for", "function", "if", "implements", "import", "in", "instanceof", "interface", "let", "new",
            "null", "package", "private", "protected", "public", "return", "static", "super", "switch", "this", "throw",
            "true", "try", "typeof", "var", "void", "while", "with", "yield");

    /** A parameter's name as JavaScript may bind it: a reserved word gets {@code _} after it. */
    static String safe(String name) {
        return RESERVED.contains(name) ? name + "_" : name;
    }

    /** A name usable in JavaScript: dots joined with underscores. */
    static String ident(String name) {
        return name.replace('.', '_');
    }
}
