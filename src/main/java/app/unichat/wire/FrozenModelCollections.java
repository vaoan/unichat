package app.unichat.wire;

import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.deser.BeanDeserializerBuilder;
import com.fasterxml.jackson.databind.deser.BeanDeserializerModifier;
import com.fasterxml.jackson.databind.deser.SettableBeanProperty;
import com.fasterxml.jackson.databind.deser.std.StdDelegatingDeserializer;
import com.fasterxml.jackson.databind.type.TypeFactory;
import com.fasterxml.jackson.databind.util.Converter;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A model object's lists, sets and maps as they come over the wire: unmodifiable all through, in the order they were
 * sent, as the model's own setters make them where it was made. Jackson writes the model's fields directly
 * ({@link WireJson}), past those setters: without this a window's chat held an {@code ArrayList} of members and a
 * {@code HashSet} of the names typing (changeable through its accessors, and out of the order the screen names them in).
 */
final class FrozenModelCollections extends BeanDeserializerModifier {
    private static final long serialVersionUID = 1L;
    private static final String MODEL = "app.unichat.model.";

    @Override
    public BeanDeserializerBuilder updateBuilder(DeserializationConfig config, BeanDescription desc, BeanDeserializerBuilder builder) {
        if (!desc.getBeanClass().getName().startsWith(MODEL)) return builder;
        List<SettableBeanProperty> frozen = new ArrayList<>();
        for (Iterator<SettableBeanProperty> it = builder.getProperties(); it.hasNext(); ) {
            SettableBeanProperty p = it.next();
            JavaType t = p.getType();
            if (t.isCollectionLikeType() || t.isMapLikeType()) frozen.add(p.withValueDeserializer(new StdDelegatingDeserializer<>(new Freezing(t))));
        }
        for (SettableBeanProperty p : frozen) builder.addOrReplaceProperty(p, true);
        return builder;
    }

    /** Read as the ordered kind of its type ({@link #ordered}), then made unmodifiable, what it holds too. */
    private record Freezing(JavaType type) implements Converter<Object, Object> {
        @Override public @Nullable Object convert(@Nullable Object value) { return frozen(value); }

        @Override public JavaType getInputType(TypeFactory types) { return ordered(type, types); }

        @Override public JavaType getOutputType(TypeFactory types) { return type; }
    }

    /** {@code t} as the kind that keeps the order it's read in: a set a {@code LinkedHashSet}, a map a {@code LinkedHashMap}. */
    private static JavaType ordered(JavaType t, TypeFactory types) {
        if (t.isMapLikeType() && Map.class.isAssignableFrom(t.getRawClass())) {
            return types.constructMapType(LinkedHashMap.class, t.getKeyType(), ordered(t.getContentType(), types));
        }
        if (t.isCollectionLikeType() && Set.class.isAssignableFrom(t.getRawClass())) {
            return types.constructCollectionType(LinkedHashSet.class, ordered(t.getContentType(), types));
        }
        if (t.isCollectionLikeType() && Collection.class.isAssignableFrom(t.getRawClass())) {
            return types.constructCollectionType(ArrayList.class, ordered(t.getContentType(), types));
        }
        return t;
    }

    /**
     * {@code value}, as Jackson just read it ({@link #ordered}: fresh, changeable, nobody else's), made unmodifiable where it
     * is, and each list, set or map in it: wrapped, never copied. A set's members are kept as read unless one is itself a
     * list, set or map (then it's copied to hold their frozen kind, in its order).
     */
    @SuppressWarnings("unchecked") // the ordered kinds Jackson read into: their members are Objects
    private static @Nullable Object frozen(@Nullable Object value) {
        if (value instanceof Map<?, ?> m) {
            ((Map<Object, @Nullable Object>) m).replaceAll((k, v) -> frozen(v));
            return Collections.unmodifiableMap(m);
        }
        if (value instanceof List<?> l) {
            ((List<@Nullable Object>) l).replaceAll(FrozenModelCollections::frozen);
            return Collections.unmodifiableList(l);
        }
        if (value instanceof Set<?> s) {
            if (s.stream().noneMatch(v -> v instanceof Collection<?> || v instanceof Map<?, ?>)) return Collections.unmodifiableSet(s);
            Set<@Nullable Object> holding = new LinkedHashSet<>();
            for (Object v : s) holding.add(frozen(v));
            return Collections.unmodifiableSet(holding);
        }
        return value;
    }
}
