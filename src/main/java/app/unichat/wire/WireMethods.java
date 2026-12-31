package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/** What both sides of the wire agree on about a role's methods: which one a call names, and how its values are written. */
final class WireMethods {
    private WireMethods() {}

    /** A method asked for by name: its role, its name and how many values it takes. */
    private record Named(Class<?> role, String name, int count) {}

    /**
     * The forms each method asked for has, worked out once: reading a role's methods by reflection on every call and
     * every event copied every method of the role each time. Only names that exist are kept, so what a caller makes up
     * keeps nothing.
     */
    private static final Map<Named, List<Method>> FORMS = new ConcurrentHashMap<>();
    /** How many times a role's methods were read by reflection: a test's seam. */
    private static final LongAdder SCANS = new LongAdder();

    static long scans() { return SCANS.sum(); }

    /**
     * The method {@code name} of {@code role} taking {@code count} values; among several, the one whose parameter types
     * are {@code types} (class names, as a Java caller sends them). A caller in another language names a method that
     * has one form for that count.
     */
    static Method find(Class<?> role, String name, int count, JsonNode types) {
        Named key = new Named(role, name, count);
        List<Method> found = FORMS.get(key);
        if (found == null) {
            found = forms(role, name, count);
            List<Method> had = found.isEmpty() ? null : FORMS.putIfAbsent(key, found);
            if (had != null) found = had;
        }
        if (found.size() > 1 && types.isArray()) {
            Object[] named = names(types);
            found = found.stream().filter(m -> Arrays.equals(Arrays.stream(m.getParameterTypes()).map(Class::getName).toArray(), named)).toList();
        }
        if (found.size() != 1) {
            throw new IllegalArgumentException(found.isEmpty() ? "No method " + name + " with " + count + " values in " + role.getSimpleName()
                    : "Several methods " + name + " with " + count + " values in " + role.getSimpleName() + ": name their types");
        }
        return found.getFirst();
    }

    /** Every form of {@code name} with {@code count} values in {@code role}: the same one inherited through several interfaces is one. */
    private static List<Method> forms(Class<?> role, String name, int count) {
        SCANS.increment();
        List<Method> found = new ArrayList<>();
        for (Method m : role.getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == count && !java.lang.reflect.Modifier.isStatic(m.getModifiers())) found.add(m);
        }
        Map<List<Class<?>>, Method> bySignature = new java.util.LinkedHashMap<>();
        for (Method m : found) bySignature.merge(List.of(m.getParameterTypes()), m, (a, b) -> a.getDeclaringClass().isAssignableFrom(b.getDeclaringClass()) ? b : a);
        return List.copyOf(bySignature.values());
    }

    private static Object[] names(JsonNode types) {
        Object[] out = new Object[types.size()];
        for (int i = 0; i < out.length; i++) out[i] = types.get(i).asText();
        return out;
    }

    /** The class a declared type is of: {@code List} for {@code List<String>}. */
    static Class<?> raw(Type t) {
        return switch (t) {
            case Class<?> c -> c;
            case ParameterizedType p -> raw(p.getRawType());
            case WildcardType w -> raw(w.getUpperBounds()[0]);
            case TypeVariable<?> v -> raw(v.getBounds()[0]);
            default -> Object.class;
        };
    }

    /** What a callback that can't wait for the window's answer gives back: nothing, or zero. */
    static @Nullable Object zero(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class || type == short.class || type == byte.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0;
        if (type == float.class) return 0f;
        if (type == char.class) return '\0';
        return null;
    }

    /** {@code value} written as JSON for its declared {@code type} (so one of a family carries its class). */
    static JsonNode tree(ObjectMapper json, @Nullable Object value, Type type) throws IOException {
        return tree(json, value, type, null);
    }

    /** {@code value} as {@code type} says, its files named by handle when {@code files} is given. */
    static JsonNode tree(ObjectMapper json, @Nullable Object value, Type type, WireJson.@Nullable FileNames files) throws IOException {
        return json.readTree(json.writerFor(json.getTypeFactory().constructType(type)).withAttribute(WireJson.FILES, files).writeValueAsString(value));
    }

    /** One value of a query string, or null. */
    static @Nullable String query(URI uri, String key) {
        String q = uri.getRawQuery();
        if (q == null) return null;
        for (String part : q.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(key)) return URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8);
        }
        return null;
    }

    /**
     * Whether a method lets go of the callbacks it's given ({@code removeListener}, {@code removeX}): once it returns,
     * neither side holds them, so the window they belong to can be freed. A method that answers with a future holds its
     * callbacks (a job's progress) until the future ends, whatever its name.
     */
    static boolean lets(String method) {
        return method.startsWith("remove");
    }

    /**
     * Whether a method puts its callback in place of the one before ({@code onSaveFailure(c)}: named "on…", one
     * callback, nothing answered): the one replaced, or taken away by null, is held by neither side any more.
     */
    static boolean places(Method m) {
        return m.getName().startsWith("on") && m.getReturnType() == void.class && m.getParameterCount() == 1
                && WireJson.staysThere(m.getParameterTypes()[0]);
    }

    /**
     * Whether a callback of {@code type} answers something (a {@code Supplier}): it runs where it was made and the core
     * hears nothing back, so one that answers can't cross the wire.
     */
    static boolean answers(Class<?> type) {
        for (Method m : type.getMethods()) {
            if (java.lang.reflect.Modifier.isAbstract(m.getModifiers()) && m.getReturnType() != void.class) return true;
        }
        return false;
    }

    /** Refuses a callback of {@code type} that answers ({@link #answers}). */
    static void callable(Class<?> type) {
        if (answers(type)) {
            throw new IllegalArgumentException("A " + type.getSimpleName() + " answers: a callback over the wire can't; pass what it would give");
        }
    }

    /** Whether {@code m} only reads ({@link app.unichat.api.Reads}): waited for briefly, asked again on a dead connection. */
    static boolean reads(Method m) {
        return m.isAnnotationPresent(app.unichat.api.Reads.class);
    }

    /** The "remove…" that undoes {@code add} ({@code addListener}, {@code removeListener}, same parameters), or null. */
    static @Nullable Method remover(Class<?> type, Method add) {
        if (!add.getName().startsWith("add")) return null;
        try {
            return type.getMethod("remove" + add.getName().substring(3), add.getParameterTypes());
        } catch (NoSuchMethodException none) {
            return null;
        }
    }
}
