package app.unichat.wire;

import app.unichat.api.CookieSpec;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.model.RoomFeatures;
import app.unichat.model.TextFormat;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.module.SimpleModule;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * How a copy of each model class without an empty constructor is made on the other side: through its constructor
 * (which checks what it's given, as it does here), named for Jackson here so the model knows nothing of the wire; the
 * rest of its fields are then set from what came, its lists, sets and maps unmodifiable and in order
 * ({@link FrozenModelCollections}). A new such class crossing the wire gets its line here
 * ({@code WireModelTest} fails until it does).
 */
final class ModelCopies {
    private ModelCopies() {}

    static SimpleModule module() {
        SimpleModule m = new SimpleModule("unichat-model-copies");
        m.setMixInAnnotation(Chat.class, ChatCopy.class);
        m.setMixInAnnotation(Message.class, MessageCopy.class);
        m.setMixInAnnotation(RoomFeatures.class, FeaturesCopy.class);
        m.setMixInAnnotation(CookieSpec.class, CookieSpecCopy.class);
        m.setDeserializerModifier(new FrozenModelCollections());
        return m;
    }

    @SuppressWarnings("unused") // read by Jackson: its constructor names Chat's
    static final class ChatCopy {
        @JsonCreator
        @SuppressWarnings("lgtm[java/unused-parameter]") // a mix-in: Jackson reads only the parameters' names and types
        ChatCopy(@JsonProperty("id") String id) { /* only its signature is read: Jackson takes it for the model class's */ }
    }

    @SuppressWarnings("unused") // read by Jackson: its constructor names Message's
    static final class MessageCopy {
        @JsonCreator
        @SuppressWarnings("lgtm[java/unused-parameter]") // a mix-in: Jackson reads only the parameters' names and types
        MessageCopy(@JsonProperty("id") String id, @JsonProperty("chatId") String chatId, @JsonProperty("senderId") String senderId,
                    @JsonProperty("senderName") @Nullable String senderName, @JsonProperty("outgoing") boolean outgoing,
                    @JsonProperty("timestamp") Instant timestamp) { /* only its signature is read */ }
    }

    @SuppressWarnings({"unused", "PMD.ExcessiveParameterList"}) // read by Jackson: its constructor names RoomFeatures', all of its fields
    static final class FeaturesCopy {
        @JsonCreator
        @SuppressWarnings("lgtm[java/unused-parameter]") // a mix-in: Jackson reads only the parameters' names and types
        FeaturesCopy(@JsonProperty("unrestricted") boolean unrestricted, @JsonProperty("edit") int edit,
                     @JsonProperty("editMaxAgeSec") long editMaxAgeSec, @JsonProperty("delete") int delete,
                     @JsonProperty("deleteMaxAgeSec") long deleteMaxAgeSec, @JsonProperty("deleteForMe") boolean deleteForMe,
                     @JsonProperty("reply") int reply, @JsonProperty("reaction") int reaction, @JsonProperty("reactionCount") int reactionCount,
                     @JsonProperty("allowedReactions") @Nullable List<String> allowedReactions,
                     @JsonProperty("files") @Nullable Map<String, Long> files, @JsonProperty("anyFile") boolean anyFile,
                     @JsonProperty("mimes") @Nullable Map<String, Set<String>> mimes,
                     @JsonProperty("formats") Set<TextFormat> formats) { /* only its signature is read */ }
    }

    @SuppressWarnings("unused") // read by Jackson: its constructor names CookieSpec's
    static final class CookieSpecCopy {
        @JsonCreator
        @SuppressWarnings("lgtm[java/unused-parameter]") // a mix-in: Jackson reads only the parameters' names and types
        CookieSpecCopy(@JsonProperty("network") Network network, @JsonProperty("required") Set<String> required,
                       @JsonProperty("optional") Set<String> optional, @JsonProperty("domains") Set<String> domains) { /* only its signature is read */ }
    }
}
