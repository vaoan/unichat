package app.unichat.wire;

import app.unichat.api.Core;
import app.unichat.service.ChatService;
import app.unichat.service.Saving;

import java.lang.reflect.Method;

/**
 * A window's side of {@link CoreRoles#full}: every role of {@link Core} set to the core's, called through the wire, and
 * the session's service and what it saves as the window holds them.
 */
public final class RemoteCore {
    private final ChatService chat;
    private final Saving saving;

    private RemoteCore(ChatService chat, Saving saving) {
        this.chat = chat;
        this.saving = saving;
    }

    /** Sets {@link Core}'s roles to the core's behind {@code client}, and gives the session's service and saving. */
    public static RemoteCore use(WireClient client) {
        for (Method getter : CoreRoles.coreGetters()) {
            try {
                Core.class.getMethod("use", getter.getReturnType()).invoke(null, client.role(getter.getName(), getter.getReturnType()));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Core.use(" + getter.getReturnType().getSimpleName() + ")", e);
            }
        }
        return new RemoteCore(client.role(CoreRoles.CHAT, ChatService.class), client.role(CoreRoles.SAVING, Saving.class));
    }

    /** The session's service, called through the wire. */
    public ChatService chat() { return chat; }

    /** What the session's chats save, called through the wire. */
    public Saving saving() { return saving; }
}
