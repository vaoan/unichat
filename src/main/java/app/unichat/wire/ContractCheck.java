package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Checks a value against the contract's schemas: the subset {@link ContractSchemas} writes ({@code type}, with
 * {@code "null"}; {@code properties}, {@code required}, {@code additionalProperties}; {@code enum}, {@code const},
 * {@code items}, {@code oneOf} by {@code @type}, {@code anyOf}, {@code $ref}, and {@code x-role}). Each problem is a path
 * and a reason, never the value: what a window sends is a stranger's, and problems may be logged.
 */
public final class ContractCheck {
    /**
     * The system property that has answers checked: {@code strict} fails a mismatched one (surefire sets it), any other
     * value logs it once (a developer's run). Unset, as the shipped app runs, no answer is walked: what the core answers
     * is its own code's, held to the contract by the tests, and walking every answer cost the core most of its time
     * idle. A window's arguments are a stranger's and are checked always ({@link #arguments}).
     */
    public static final String PROPERTY = "unichat.contractChecks";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ContractSchemas SCHEMAS = new ContractSchemas();
    private static final Map<Method, Form> FORMS = new ConcurrentHashMap<>();
    private static final Set<String> TOLD = ConcurrentHashMap.newKeySet();
    /** How many answers were walked: a test's seam, to see the shipped app walks none. */
    private static final java.util.concurrent.atomic.LongAdder WALKED = new java.util.concurrent.atomic.LongAdder();

    /** A method's form (its parameters and result) and the definitions they refer to. */
    record Form(ObjectNode form, ObjectNode defs) {}

    /** What is wrong in a value that broke the contract: the paths and reasons. */
    public static final class Broken extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        Broken(String where, List<String> problems) {
            super("Not as the contract says (" + where + "): " + String.join("; ", problems));
        }
    }

    private ContractCheck() {}

    /** Whether a mismatched answer fails ({@code -Dunichat.contractChecks=strict}) rather than being logged once. */
    public static boolean strict() {
        return "strict".equals(System.getProperty(PROPERTY));
    }

    /** Whether answers are checked at all ({@link #PROPERTY} set): never in the shipped app. */
    static boolean checksAnswers() {
        return System.getProperty(PROPERTY) != null;
    }

    /** How many answers were walked so far. */
    static long answersWalked() {
        return WALKED.sum();
    }

    /** {@code m}'s form, written once. */
    static Form form(Method m) {
        return FORMS.computeIfAbsent(m, k -> {
            synchronized (SCHEMAS) {
                ObjectNode form = SCHEMAS.method(k);
                ObjectNode defs = JSON.createObjectNode();
                SCHEMAS.defs().forEach(defs::set);
                return new Form(form, defs);
            }
        });
    }

    /** Throws {@link Broken} when the arguments a window sent for {@code m} break the contract. */
    static void arguments(Method m, JsonNode args) {
        Form f = form(m);
        List<String> problems = new ArrayList<>();
        JsonNode params = f.form().path("params");
        for (int i = 0; i < params.size() && i < args.size(); i++) walk(args.get(i), params.get(i), f.defs(), "$.args[" + i + "]", problems);
        if (!problems.isEmpty()) throw new Broken(m.getName(), problems);
    }

    /**
     * When {@code value}, answered by {@code m}, breaks the contract: throws {@link Broken} when strict, else logs it once;
     * nothing at all when answers aren't checked ({@link #checksAnswers}).
     */
    static void answer(Method m, JsonNode value) {
        if (!checksAnswers()) return;
        WALKED.increment();
        Form f = form(m);
        List<String> problems = problems(value, f.form().path("result"), f.defs(), "$.value");
        if (problems.isEmpty()) return;
        Broken broken = new Broken(m.getDeclaringClass().getSimpleName() + "." + m.getName(), problems);
        if (strict()) throw broken;
        if (TOLD.add(m.toString())) System.err.println(broken.getMessage());
    }

    /** Each problem of {@code value} against {@code schema}, whose {@code $ref}s are to {@code defs}. */
    public static List<String> problems(JsonNode value, JsonNode schema, JsonNode defs) {
        return problems(value, schema, defs, "$");
    }

    private static List<String> problems(JsonNode value, JsonNode schema, JsonNode defs, String path) {
        List<String> out = new ArrayList<>();
        walk(value, schema, defs, path, out);
        return out;
    }

    private static void walk(JsonNode v, JsonNode s, JsonNode defs, String path, List<String> out) {
        if (s.has("$ref")) {
            walk(v, defs.path(s.get("$ref").asText().substring("#/$defs/".length())), defs, path, out);
            return;
        }
        if (s.has("anyOf")) {
            for (JsonNode one : s.get("anyOf")) {
                if (problems(v, one, defs, path).isEmpty()) return;
            }
            out.add(path + ": none of the forms it may take");
            return;
        }
        if (s.has("oneOf")) {
            kind(v, s.get("oneOf"), defs, path, out);
            return;
        }
        if (s.has("x-role")) {
            boolean id = v.isObject() && v.size() == 1 && (v.path("callback").isTextual() || v.path("ref").isTextual());
            if (!id) out.add(path + ": expected a callback or a role's ref");
            return;
        }
        if (s.has("const")) {
            if (!s.get("const").equals(v)) out.add(path + ": expected " + s.get("const"));
            return;
        }
        if (s.has("enum")) {
            boolean found = false;
            for (JsonNode e : s.get("enum")) found |= e.equals(v);
            if (!found) out.add(path + ": not one of " + s.get("enum"));
            return;
        }
        if (s.has("type") && !typed(v, s.get("type"), path, out)) return;
        if (v.isArray() && s.has("items")) {
            for (int i = 0; i < v.size(); i++) walk(v.get(i), s.get("items"), defs, path + "[" + i + "]", out);
        }
        if (v.isObject()) fields(v, s, defs, path, out);
    }

    /** One of a family: the kind its {@code @type} names. */
    private static void kind(JsonNode v, JsonNode kinds, JsonNode defs, String path, List<String> out) {
        if (v.isNull()) {
            out.add(path + ": expected one of the family, got null");
            return;
        }
        String type = v.path("@type").asText(null);
        if (type == null) {
            out.add(path + ": a kind of the family without @type");
            return;
        }
        for (JsonNode k : kinds) {
            JsonNode def = k.has("$ref") ? defs.path(k.get("$ref").asText().substring("#/$defs/".length())) : k;
            if (type.equals(def.path("properties").path("@type").path("const").asText(null))) {
                walk(v, def, defs, path, out);
                return;
            }
        }
        if (!kinds.isEmpty()) out.add(path + ": no kind named " + type);
    }

    private static boolean typed(JsonNode v, JsonNode type, String path, List<String> out) {
        List<String> allowed = new ArrayList<>();
        if (type.isArray()) for (JsonNode t : type) allowed.add(t.asText());
        else allowed.add(type.asText());
        for (String t : allowed) if (is(v, t)) return true;
        out.add(path + ": expected " + String.join(" or ", allowed) + ", got " + name(v));
        return false;
    }

    private static boolean is(JsonNode v, String type) {
        return switch (type) {
            case "string" -> v.isTextual();
            case "integer" -> v.isIntegralNumber();
            case "number" -> v.isNumber();
            case "boolean" -> v.isBoolean();
            case "null" -> v.isNull();
            case "array" -> v.isArray();
            case "object" -> v.isObject();
            default -> true;
        };
    }

    private static String name(JsonNode v) {
        return switch (v.getNodeType()) {
            case STRING -> "string";
            case NUMBER -> "number";
            case BOOLEAN -> "boolean";
            case NULL -> "null";
            case ARRAY -> "array";
            case OBJECT -> "object";
            default -> "something else";
        };
    }

    private static void fields(JsonNode v, JsonNode s, JsonNode defs, String path, List<String> out) {
        JsonNode props = s.path("properties");
        for (JsonNode r : s.path("required")) {
            if (!v.has(r.asText())) out.add(path + "." + r.asText() + ": missing");
        }
        JsonNode extra = s.path("additionalProperties");
        for (Map.Entry<String, JsonNode> f : v.properties()) {
            JsonNode p = props.get(f.getKey());
            if (p != null) walk(f.getValue(), p, defs, path + "." + f.getKey(), out);
            else if (extra.isObject()) walk(f.getValue(), extra, defs, path + "." + f.getKey(), out);
            else if (extra.isBoolean() && !extra.asBoolean()) out.add(path + "." + f.getKey() + ": not in the contract");
        }
    }
}
