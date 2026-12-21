package app.unichat.wire;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.BeanDescription;
import com.fasterxml.jackson.databind.DeserializationConfig;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationConfig;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.module.SimpleDeserializers;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.module.SimpleSerializers;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.Serial;
import java.util.Optional;

/**
 * What may be there or not ({@code Optional}, a link's preview) on the wire: its value when there, null when not. Read
 * and written as the type inside it, so an app interface there carries its {@code @type} too.
 */
final class Optionals {
    private Optionals() {}

    static SimpleModule module() {
        SimpleModule m = new SimpleModule("optionals");
        m.setSerializers(new SimpleSerializers() {
            @Serial private static final long serialVersionUID = 1L;

            @Override
            public @Nullable JsonSerializer<?> findSerializer(SerializationConfig config, JavaType type, BeanDescription bean) {
                return type.getRawClass() == Optional.class ? new Writer(type.containedTypeOrUnknown(0)) : super.findSerializer(config, type, bean);
            }
        });
        m.setDeserializers(new SimpleDeserializers() {
            @Serial private static final long serialVersionUID = 1L;

            @Override
            public @Nullable JsonDeserializer<?> findBeanDeserializer(JavaType type, DeserializationConfig config, BeanDescription bean)
                    throws com.fasterxml.jackson.databind.JsonMappingException {
                return type.getRawClass() == Optional.class ? new Reader(type.containedTypeOrUnknown(0)) : super.findBeanDeserializer(type, config, bean);
            }
        });
        return m;
    }

    /** Its value as the type inside, or null. */
    private static final class Writer extends StdSerializer<Optional<?>> {
        @Serial private static final long serialVersionUID = 1L;
        private final JavaType content;

        Writer(JavaType content) {
            super(Optional.class, false);
            this.content = content;
        }

        @Override
        public void serialize(Optional<?> value, JsonGenerator gen, SerializerProvider provider) throws IOException {
            if (value.isEmpty()) gen.writeNull();
            else provider.findTypedValueSerializer(content, true, null).serialize(value.orElseThrow(), gen, provider);
        }
    }

    /** The type inside, read from the value; empty for null. */
    private static final class Reader extends StdDeserializer<Optional<?>> {
        @Serial private static final long serialVersionUID = 1L;
        private final JavaType content;

        Reader(JavaType content) {
            super(Optional.class);
            this.content = content;
        }

        @Override
        public Optional<?> deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            return Optional.ofNullable(ctxt.readValue(p, content));
        }

        @Override
        public Optional<?> getNullValue(DeserializationContext ctxt) { return Optional.empty(); }
    }
}
