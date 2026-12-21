package app.unichat.wire;

import app.unichat.api.Core;
import app.unichat.service.ChatService;
import app.unichat.service.Saving;
import app.unichat.service.Savings;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the core serves to a window on the wire, by name: least of all. A web window gets the chats as
 * {@link ChatWindow} ({@code "chat"}) and the texts in the person's language ({@code "texts"}); never the settings, the
 * sign-ins, the keys or the files, since a token that leaks must give no more than the chats. The app's own window
 * gets {@link #full}: everything it reaches today, its token kept where only the person can read it.
 */
public final class CoreRoles {
    /** The chats. */
    public static final String CHAT = "chat";
    /** The person's language. */
    public static final String TEXTS = "texts";
    /** What the session's chats save ({@link Savings}). */
    public static final String SAVING = "saving";
    /** The session as the core runs it: its cloud, what it tells a window, its end. */
    public static final String SESSION = "session";

    private CoreRoles() {}

    /** A web window's roles for the session {@code svc}. */
    public static Map<String, WireServer.Role> web(ChatService svc) {
        Map<String, WireServer.Role> roles = new LinkedHashMap<>();
        roles.put(CHAT, new WireServer.Role(ChatWindow.class, ChatWindow.of(svc)));
        roles.put(TEXTS, new WireServer.Role(Texts.class, Texts.CORE));
        return roles;
    }

    /**
     * The app's own window's roles for the session {@code svc}: the whole service, the texts, what it saves, and each of
     * {@link Core}'s, named as its getter ({@code "preferences"}, {@code "updates"}, …), as they are now.
     */
    public static Map<String, WireServer.Role> full(ChatService svc) { return full(svc, null); }

    /** The same, and the session as the core runs it ({@link #SESSION}), for a window in another process. */
    public static Map<String, WireServer.Role> full(ChatService svc, app.unichat.service.@org.jspecify.annotations.Nullable Session session) {
        Map<String, WireServer.Role> roles = new LinkedHashMap<>();
        if (session != null) roles.put(SESSION, new WireServer.Role(app.unichat.service.Session.class, session));
        roles.put(CHAT, new WireServer.Role(ChatService.class, svc));
        roles.put(TEXTS, new WireServer.Role(Texts.class, Texts.CORE));
        roles.put(SAVING, new WireServer.Role(Saving.class, Savings.of(svc)));
        for (Method getter : coreGetters()) {
            try {
                roles.put(getter.getName(), new WireServer.Role(getter.getReturnType(), getter.invoke(null)));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Core." + getter.getName() + "()", e);
            }
        }
        return roles;
    }

    /** {@link Core}'s getters: static, no parameters, a role's interface, and a {@code use} that sets it. */
    static java.util.List<Method> coreGetters() {
        java.util.List<Method> found = new java.util.ArrayList<>();
        for (Method m : Core.class.getMethods()) {
            if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 0 && m.getReturnType().isInterface()) found.add(m);
        }
        found.sort(java.util.Comparator.comparing(Method::getName));
        return found;
    }
}
