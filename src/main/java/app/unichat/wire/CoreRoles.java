package app.unichat.wire;

import app.unichat.service.ChatService;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the core serves to a window on the wire, by name: least of all. A web window gets the chats as
 * {@link ChatWindow} ({@code "chat"}) and the texts in the person's language ({@code "texts"}); never the settings, the
 * sign-ins, the keys or the files, since a token that leaks must give no more than the chats.
 */
public final class CoreRoles {
    /** The chats. */
    public static final String CHAT = "chat";
    /** The person's language. */
    public static final String TEXTS = "texts";

    private CoreRoles() {}

    /** A web window's roles for the session {@code svc}. */
    public static Map<String, WireServer.Role> web(ChatService svc) {
        Map<String, WireServer.Role> roles = new LinkedHashMap<>();
        roles.put(CHAT, new WireServer.Role(ChatWindow.class, ChatWindow.of(svc)));
        roles.put(TEXTS, new WireServer.Role(Texts.class, Texts.CORE));
        return roles;
    }
}
