package app.unichat.wire;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.AnnotatedArrayType;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * A Java type as JSON Schema (2020-12), as {@link WireJson} writes its values: records and the model's classes by their
 * fields, closed; a family (sealed, or an interface or abstract class of the app) as one of its kinds, each carrying
 * {@code "@type"}; dates, durations and paths as text (a path is a file handle on the wire, {@code "x-handle"}); a
 * future as what it gives ({@code "x-job"}); a role or a callback as what it is called by. Every class of the app gets
 * one definition, by its name without the package, kept in {@link #defs}.
 */
final class ContractSchemas {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final Map<String, ObjectNode> defs = new TreeMap<>();
    /** The roles and callbacks met on the way, by name, so their methods can be written too. */
    private final Map<String, Class<?>> roles = new TreeMap<>();

    /** Every definition written so far, by name. */
    Map<String, ObjectNode> defs() { return defs; }

    /** The roles (and callbacks) met on the way, by name. */
    Map<String, Class<?>> roles() { return roles; }

    /** The definition's name of an app class: its name without the package, nested ones joined by dots. */
    static String name(Class<?> c) {
        String full = c.getName();
        return full.substring(c.getPackageName().length() + 1).replace('$', '.');
    }

    /** The schema of a value declared as {@code t}, which may be null when {@code t} says so (JSpecify's {@code @Nullable}). */
    ObjectNode of(AnnotatedType t) {
        ObjectNode s = plain(t);
        return nullable(t) ? orNull(s) : s;
    }

    static boolean nullable(AnnotatedType t) {
        return t.isAnnotationPresent(Nullable.class);
    }

    private static ObjectNode orNull(ObjectNode s) {
        if (s.has("type") && s.get("type").isTextual()) {
            ArrayNode both = JSON.createArrayNode().add(s.get("type").asText()).add("null");
            s.set("type", both);
            return s;
        }
        ObjectNode any = JSON.createObjectNode();
        any.putArray("anyOf").add(s).add(JSON.createObjectNode().put("type", "null"));
        return any;
    }

    private ObjectNode plain(AnnotatedType at) {
        Type t = at.getType();
        Class<?> raw = WireMethods.raw(t);
        ObjectNode simple = simple(raw);
        if (simple != null) return simple;
        if (WireJson.staysThere(raw)) return app(raw); // a role or a callback, the app's or Java's (Consumer, Runnable)
        if (raw == CompletableFuture.class || raw == Optional.class) {
            ObjectNode inner = of(typeArgument(at, 0));
            if (raw == CompletableFuture.class) inner.put("x-job", true);
            return raw == Optional.class ? orNull(inner) : inner;
        }
        if (raw.isArray() || t instanceof GenericArrayType) {
            if (raw == byte[].class) return JSON.createObjectNode().put("type", "string").put("contentEncoding", "base64");
            ObjectNode a = JSON.createObjectNode().put("type", "array");
            a.set("items", at instanceof AnnotatedArrayType arr ? of(arr.getAnnotatedGenericComponentType()) : JSON.createObjectNode());
            return a;
        }
        if (Collection.class.isAssignableFrom(raw)) {
            ObjectNode a = JSON.createObjectNode().put("type", "array");
            a.set("items", of(typeArgument(at, 0)));
            if (java.util.Set.class.isAssignableFrom(raw)) a.put("uniqueItems", true);
            return a;
        }
        if (Map.class.isAssignableFrom(raw)) {
            ObjectNode o = JSON.createObjectNode().put("type", "object");
            o.set("additionalProperties", of(typeArgument(at, 1)));
            return o;
        }
        if (raw.getName().startsWith(WireJson.APP)) return app(raw);
        return JSON.createObjectNode(); // Object, a type variable: anything
    }

    /** The {@code i}th type argument of a parameterized type, or anything when there is none. */
    private static AnnotatedType typeArgument(AnnotatedType at, int i) {
        if (at instanceof AnnotatedParameterizedType p && p.getAnnotatedActualTypeArguments().length > i) {
            return p.getAnnotatedActualTypeArguments()[i];
        }
        return objectType();
    }

    private static AnnotatedType objectType() {
        try {
            return ContractSchemas.class.getDeclaredField("ANY").getAnnotatedType();
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }

    @SuppressWarnings("unused") // read reflectively: "anything", for a type with no argument given
    private static final @Nullable Object ANY = null;

    private static @Nullable ObjectNode simple(Class<?> raw) {
        if (raw == boolean.class || raw == Boolean.class) return type("boolean");
        if (raw == int.class || raw == long.class || raw == short.class || raw == byte.class
                || raw == Integer.class || raw == Long.class || raw == Short.class || raw == Byte.class) return type("integer");
        if (raw == double.class || raw == float.class || raw == Double.class || raw == Float.class) return type("number");
        if (raw == String.class || raw == char.class || raw == Character.class) return type("string");
        if (raw == Instant.class) return type("string").put("format", "date-time");
        if (raw == LocalDate.class) return type("string").put("format", "date");
        if (raw == Duration.class) return type("string").put("format", "duration");
        if (Path.class.isAssignableFrom(raw)) return type("string").put("x-handle", true);
        if (raw == void.class || raw == Void.class) return type("null");
        return null;
    }

    private static ObjectNode type(String name) {
        return JSON.createObjectNode().put("type", name);
    }

    /** A class of the app: a role or callback, a family, an enum, or a value by its fields. */
    private ObjectNode app(Class<?> c) {
        String name = name(c);
        if (WireJson.staysThere(c)) {
            roles.put(name, c);
            return JSON.createObjectNode().put("x-role", name);
        }
        if (!defs.containsKey(name)) {
            defs.put(name, JSON.createObjectNode()); // first: a value that holds itself refers to its own definition
            defs.put(name, definition(c));
        }
        return JSON.createObjectNode().put("$ref", "#/$defs/" + name);
    }

    private ObjectNode definition(Class<?> c) {
        ObjectNode d = JSON.createObjectNode().put("x-java", c.getName());
        if (c.isEnum()) {
            ArrayNode values = d.putArray("enum");
            for (Object v : c.getEnumConstants()) values.add(((Enum<?>) v).name());
            return d;
        }
        if (c.isSealed() || c.isInterface() || Modifier.isAbstract(c.getModifiers())) {
            ArrayNode kinds = d.putArray("oneOf");
            Class<?>[] permitted = c.getPermittedSubclasses();
            if (permitted != null) {
                List<Class<?>> sorted = new ArrayList<>(List.of(permitted));
                sorted.sort(Comparator.comparing(Class::getName));
                for (Class<?> k : sorted) kinds.add(app(k));
            }
            d.put("x-family", true);
            return d;
        }
        d.put("type", "object").put("additionalProperties", false);
        ObjectNode props = d.putObject("properties");
        ArrayNode required = d.putArray("required");
        props.set("@type", JSON.createObjectNode().put("const", c.getName()));
        if (c.isRecord()) {
            for (RecordComponent rc : c.getRecordComponents()) field(props, required, rc.getName(), rc.getAnnotatedType());
        } else {
            for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    int mod = f.getModifiers();
                    if (Modifier.isStatic(mod) || Modifier.isTransient(mod) || f.isSynthetic()) continue;
                    field(props, required, f.getName(), f.getAnnotatedType());
                }
            }
        }
        return d;
    }

    private void field(ObjectNode props, ArrayNode required, String name, AnnotatedType t) {
        props.set(name, of(t));
        if (!nullable(t)) required.add(name);
    }

    /** One method as the contract writes it: its parameters, what it answers, its Java parameter types (to name an overload). */
    ObjectNode method(Method m) {
        ObjectNode out = JSON.createObjectNode();
        ArrayNode params = out.putArray("params");
        ArrayNode types = out.putArray("types");
        java.lang.reflect.Parameter[] ps = m.getParameters();
        AnnotatedType[] ats = m.getAnnotatedParameterTypes();
        for (int i = 0; i < ats.length; i++) {
            ObjectNode p = of(ats[i]);
            p.put("x-name", ps[i].isNamePresent() ? ps[i].getName() : "arg" + i);
            params.add(p);
            types.add(m.getParameterTypes()[i].getName());
        }
        out.set("result", of(m.getAnnotatedReturnType()));
        if (WireMethods.reads(m)) out.put("reads", true); // asking changes nothing: a window may wait less, and ask again
        return out;
    }
}
