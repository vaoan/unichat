package app.unichat.wire;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.jsontype.BasicPolymorphicTypeValidator;
import com.fasterxml.jackson.databind.jsontype.PolymorphicTypeValidator;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;

import java.io.IOException;
import java.io.Serial;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.function.Function;

/**
 * How values cross the wire: plain JSON any language reads. Records and the model's classes go as their fields (a
 * class without an empty constructor is made through the one {@link ModelCopies} names, then its fields set); dates,
 * durations and paths as text. One of a family (a sealed interface or an abstract class of the app) carries its class in
 * {@code "@type"}, and only a class of the app may be named there: what arrives never chooses another class to make.
 */
public final class WireJson {
    /** Where every class named in {@code "@type"} must live. */
    static final String APP = "app.unichat.";

    private WireJson() {}

    /** The mapper both sides use. */
    public static ObjectMapper mapper() {
        PolymorphicTypeValidator onlyTheApps = BasicPolymorphicTypeValidator.builder().allowIfSubType(APP).build();
        ObjectMapper m = JsonMapper.builder()
                .visibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
                .visibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
                .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
                .configure(MapperFeature.ALLOW_FINAL_FIELDS_AS_MUTATORS, true)
                .build();
        m.setDefaultTyping(new Families(onlyTheApps));
        m.registerModule(texts());
        m.registerModule(ModelCopies.module());
        m.registerModule(Optionals.module());
        return m;
    }

    /** Dates, durations and paths as text. */
    private static SimpleModule texts() {
        SimpleModule mod = new SimpleModule("unichat-wire");
        mod.addSerializer(Instant.class, ToStringSerializer.instance);
        mod.addSerializer(Duration.class, ToStringSerializer.instance);
        mod.addSerializer(LocalDate.class, ToStringSerializer.instance);
        mod.addSerializer(Path.class, new ToStringSerializer(Path.class) {
            @Serial private static final long serialVersionUID = 1L;

            @Override public void serialize(Object value, JsonGenerator gen, SerializerProvider provider) throws IOException {
                gen.writeString(provider.getAttribute(FILES) instanceof FileNames names ? names.id((Path) value) : value.toString());
            }
        });
        mod.addDeserializer(Instant.class, new FromText<>(Instant.class, Instant::parse));
        mod.addDeserializer(Duration.class, new FromText<>(Duration.class, Duration::parse));
        mod.addDeserializer(LocalDate.class, new FromText<>(LocalDate.class, LocalDate::parse));
        mod.addDeserializer(Path.class, new PathIn());
        return mod;
    }

    /** The attribute a call is written and read with when its window names files by handle ({@link FileNames}). */
    static final String FILES = "unichat.files";

    /** How a window that isn't on this disk names files: by handle, both ways ({@link FileHandles}). */
    interface FileNames {
        /** The handle the window gets for {@code file}. */
        String id(Path file);

        /** The file the window's handle names; refused when it names none of its own (a path it made up). */
        Path path(String id);
    }

    /** A path from a window: as it is, or the file its handle names. */
    private static final class PathIn extends StdDeserializer<Path> {
        @Serial private static final long serialVersionUID = 1L;

        PathIn() {
            super(Path.class);
        }

        @Override
        public Path deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            String text = p.getValueAsString();
            try {
                return ctxt.getAttribute(FILES) instanceof FileNames names ? names.path(text) : Path.of(text);
            } catch (RuntimeException e) {
                return ctxt.reportInputMismatch(Path.class, "not a file here: %s", text);
            }
        }
    }

    /** How a value is read from its text; serializable, as the deserializer holding it is. */
    @FunctionalInterface
    private interface Parse<T> extends Function<String, T>, java.io.Serializable {}

    /** A value written as one text. */
    private static final class FromText<T> extends StdDeserializer<T> {
        @Serial private static final long serialVersionUID = 1L;
        private final Parse<T> parse;

        FromText(Class<T> type, Parse<T> parse) {
            super(type);
            this.parse = parse;
        }

        @Override
        public T deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            String text = p.getValueAsString();
            try {
                return parse.apply(text);
            } catch (RuntimeException e) {
                return ctxt.reportInputMismatch(handledType(), "not a %s: %s", handledType().getSimpleName(), text);
            }
        }
    }

    /** Which values carry their class: one of a family of the app's, never a list, a map or a plain value. */
    private static final class Families extends ObjectMapper.DefaultTypeResolverBuilder {
        @Serial private static final long serialVersionUID = 1L;

        Families(PolymorphicTypeValidator validator) {
            super(ObjectMapper.DefaultTyping.NON_FINAL, validator);
            init(JsonTypeInfo.Id.CLASS, null);
            inclusion(JsonTypeInfo.As.PROPERTY);
            typeProperty("@type");
        }

        @Override
        public boolean useForType(JavaType t) {
            Class<?> raw = t.getRawClass();
            if (!raw.getName().startsWith(APP) || raw.isEnum()) return false;
            return raw.isSealed() || raw.isInterface() || Modifier.isAbstract(raw.getModifiers());
        }
    }

    /**
     * Whether a value of this type stays where it was made and is called across instead of copied: a role of the app
     * (an interface that isn't a sealed family of values), or a callback (Java's functions, a {@link Runnable}).
     */
    static boolean staysThere(Class<?> type) {
        if (!type.isInterface() || type.isSealed()) return false;
        return type.getName().startsWith(APP) || type.getPackageName().equals("java.util.function") || type == Runnable.class
                || type == java.util.concurrent.Callable.class;
    }
}
