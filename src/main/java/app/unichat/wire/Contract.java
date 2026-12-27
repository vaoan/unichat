package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * What every window answers to: the core's roles, their methods and the values they take and give, as one JSON document
 * (JSON Schema 2020-12 for the values), generated from the Java types, which stay the one source of truth. It is
 * committed as {@link #FILE}, served at {@code GET /roles}, and turned into the web window's {@code contract.js}.
 * {@code ContractTest} fails when the code and the committed file differ, and when a change breaks windows without a
 * new {@link #CURRENT} major.
 */
public final class Contract {
    /** Raise the major for a change that breaks windows ({@link #breaking}); the minor for one that only adds. */
    public static final Version CURRENT = new Version(11, 0);
    /** Where the contract is committed (and read from the class path at run time). */
    public static final String FILE = "src/main/resources/app/unichat/wire/contract.json";
    /** Where the web window's generated module is committed. */
    public static final String SCRIPT = "src/main/resources/app/unichat/wire/web/contract.js";
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT)
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    /** A contract's version: windows of another major are refused, an older minor is served. */
    public record Version(int major, int minor) {
        @Override public String toString() { return major + "." + minor; }

        /** {@code "M.m"} read, or null when it isn't one. */
        public static @org.jspecify.annotations.Nullable Version parse(@org.jspecify.annotations.Nullable String text) {
            if (text == null) return null;
            String[] parts = text.trim().split("\\.");
            if (parts.length != 2) return null;
            Integer major = app.unichat.support.Numbers.intOf(parts[0]);
            Integer minor = app.unichat.support.Numbers.intOf(parts[1]);
            return major == null || minor == null || major < 0 || minor < 0 ? null : new Version(major, minor);
        }
    }

    private Contract() {}

    /** The whole document for the roles served: its version, each role's methods, and every value's definition. */
    public static ObjectNode of(Map<String, WireServer.Role> served) {
        ContractSchemas schemas = new ContractSchemas();
        ObjectNode doc = JSON.createObjectNode();
        doc.put("$schema", "https://json-schema.org/draft/2020-12/schema");
        doc.put("version", CURRENT.toString());
        ObjectNode roles = doc.putObject("roles");
        for (Map.Entry<String, WireServer.Role> r : new TreeMap<>(served).entrySet()) {
            roles.set(r.getKey(), methods(schemas, r.getValue().type()));
        }
        // Roles handed out and callbacks, as they were met: written until no new one turns up.
        ObjectNode others = doc.putObject("handedOut");
        for (int seen = -1; seen != schemas.roles().size(); ) {
            seen = schemas.roles().size();
            for (Map.Entry<String, Class<?>> r : new TreeMap<>(schemas.roles()).entrySet()) {
                if (!others.has(r.getKey())) others.set(r.getKey(), methods(schemas, r.getValue()));
            }
        }
        ObjectNode constants = doc.putObject("constants");
        for (Map.Entry<String, WireServer.Role> r : new TreeMap<>(served).entrySet()) constants(constants, r.getKey(), r.getValue().type());
        for (Map.Entry<String, Class<?>> r : new TreeMap<>(schemas.roles()).entrySet()) constants(constants, r.getKey(), r.getValue());
        ObjectNode defs = doc.putObject("$defs");
        new TreeMap<>(schemas.defs()).forEach(defs::set);
        ObjectNode examples = doc.putObject("examples");
        for (String name : new TreeMap<>(schemas.defs()).keySet()) examples.set(name, ContractExamples.of(defs.get(name), defs));
        return doc;
    }

    /**
     * A role's text constants ({@code SignIns.PAGE}), as {@code <role>_<NAME>}: a window names what the core names with
     * them, never with a copy of the text.
     */
    private static void constants(ObjectNode out, String role, Class<?> type) {
        List<java.lang.reflect.Field> fields = new ArrayList<>(List.of(type.getFields()));
        fields.sort(Comparator.comparing(java.lang.reflect.Field::getName));
        for (java.lang.reflect.Field f : fields) {
            int mod = f.getModifiers();
            if (f.getType() != String.class || !Modifier.isStatic(mod) || !Modifier.isFinal(mod) || f.getDeclaringClass() != type) continue;
            try {
                out.put(role + "_" + f.getName(), (String) f.get(null));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    /** A role's methods by name; each name holds its forms (one usually; overloads by their Java parameter types). */
    private static ObjectNode methods(ContractSchemas schemas, Class<?> type) {
        ObjectNode out = JSON.createObjectNode();
        List<Method> all = new ArrayList<>();
        for (Method m : type.getMethods()) {
            if (Modifier.isStatic(m.getModifiers()) || m.getDeclaringClass() == Object.class || m.isSynthetic()) continue;
            if (NeverServed.to(type, m)) continue; // a window built from the contract never even sees it
            all.add(m);
        }
        all.sort(Comparator.comparing(Method::getName).thenComparingInt(Method::getParameterCount)
                .thenComparing(m -> java.util.Arrays.toString(m.getParameterTypes())));
        Map<String, Method> bySignature = new java.util.LinkedHashMap<>();
        for (Method m : all) bySignature.putIfAbsent(m.getName() + java.util.Arrays.toString(m.getParameterTypes()), m);
        for (Method m : bySignature.values()) {
            ArrayNode forms = out.has(m.getName()) ? (ArrayNode) out.get(m.getName()) : out.putArray(m.getName());
            forms.add(schemas.method(m));
        }
        return out;
    }

    /** Every role a core serves: those it always does, and a session's (what the contract describes). */
    static Map<String, WireServer.Role> served() {
        Map<String, WireServer.Role> roles = new java.util.LinkedHashMap<>(CoreRoles.always(app.unichat.api.Welcome.NONE));
        // Every window of a core alone gets the session as a role too (signing out, among others): its types are what's described.
        app.unichat.service.Session described = (app.unichat.service.Session) java.lang.reflect.Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(), new Class<?>[] {app.unichat.service.Session.class}, (proxy, method, args) -> {
                    throw new UnsupportedOperationException("only described");
                });
        roles.putAll(CoreRoles.full(new app.unichat.service.MockChatService(), described));
        return roles;
    }

    /** The web window's {@code contract.js}: one function per method form, JSDoc for the values, the contract itself. */
    public static String javascript(ObjectNode contract) {
        StringBuilder js = new StringBuilder(4096);
        js.append("// Generated by app.unichat.wire.Contract from the core's roles: never edit by hand.\n")
          .append("// Run ./mvnw -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract after changing a role, and commit this file with contract.json.\n")
          .append("import { call } from './client.js';\n\n")
          .append("export const VERSION = '").append(contract.path("version").asText()).append("';\n\n");
        for (Map.Entry<String, JsonNode> c : contract.path("constants").properties()) {
            js.append("export const ").append(c.getKey()).append(" = ").append(c.getValue().toString()).append(";\n");
        }
        if (!contract.path("constants").isEmpty()) js.append('\n');
        for (Map.Entry<String, JsonNode> d : contract.path("$defs").properties()) {
            js.append(ContractScript.typedef(d.getKey(), d.getValue()));
        }
        functions(js, contract.path("roles"), false);
        functions(js, contract.path("handedOut"), true);
        try {
            js.append("\nexport const CONTRACT = ").append(new ObjectMapper().writeValueAsString(contract)).append(";\n");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return js.toString();
    }

    private static void functions(StringBuilder js, JsonNode roles, boolean handedOut) {
        for (Map.Entry<String, JsonNode> role : roles.properties()) {
            for (Map.Entry<String, JsonNode> method : role.getValue().properties()) {
                JsonNode forms = method.getValue();
                for (int i = 0; i < forms.size(); i++) {
                    js.append(ContractScript.function(role.getKey(), method.getKey(), forms, i, handedOut));
                }
            }
        }
    }

    /** One line per change from {@code before} to {@code after} that breaks a window built for {@code before}. */
    public static List<String> breaking(JsonNode before, JsonNode after) {
        List<String> out = new ArrayList<>();
        for (String section : List.of("roles", "handedOut")) {
            for (Map.Entry<String, JsonNode> role : before.path(section).properties()) {
                JsonNode now = after.path(section).path(role.getKey());
                if (now.isMissingNode()) {
                    out.add("role " + role.getKey() + " removed");
                    continue;
                }
                for (Map.Entry<String, JsonNode> method : role.getValue().properties()) {
                    JsonNode forms = now.path(method.getKey());
                    for (JsonNode form : method.getValue()) {
                        if (!hasForm(forms, form)) out.add(role.getKey() + "." + method.getKey() + form.path("types") + " removed or changed");
                    }
                }
            }
        }
        for (Map.Entry<String, JsonNode> def : before.path("$defs").properties()) {
            JsonNode now = after.path("$defs").path(def.getKey());
            if (now.isMissingNode()) {
                out.add("value " + def.getKey() + " removed");
                continue;
            }
            ContractChanges.def(def.getKey(), def.getValue(), now, out);
        }
        return out;
    }

    private static boolean hasForm(JsonNode forms, JsonNode form) {
        for (JsonNode f : forms) {
            if (f.path("types").equals(form.path("types")) && ContractChanges.sameParams(f.path("params"), form.path("params"))
                    && ContractChanges.same(f.path("result"), form.path("result"))) return true;
        }
        return false;
    }

    /** The contract for {@code served}, written as committed. */
    static String text(Map<String, WireServer.Role> served) throws IOException {
        return JSON.writeValueAsString(of(served)) + "\n";
    }

    /** Writes {@link #FILE} and {@link #SCRIPT} from the window's roles (the {@code contract} execution of the build). */
    public static void main(String[] args) throws IOException {
        Map<String, WireServer.Role> roles = served();
        ObjectNode contract = of(roles);
        Files.writeString(Path.of(FILE), JSON.writeValueAsString(contract) + "\n", StandardCharsets.UTF_8);
        Files.writeString(Path.of(SCRIPT), javascript(contract), StandardCharsets.UTF_8);
    }
}
