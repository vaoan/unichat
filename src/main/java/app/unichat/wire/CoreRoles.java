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
 * What the core serves to a window on the wire, by name. Every window gets every role ({@link #window}): a window can do
 * all Unichat does. What none that isn't on this disk is served is the generic methods ({@link NeverServed}): a
 * setting by its key, a program to start; and a file it names is only ever one of its handles ({@link FileHandles}).
 */
public final class CoreRoles {
    /** The chats. */
    public static final String CHAT = "chat";
    /** The person's language. */
    public static final String TEXTS = "texts";
    /** What the session's chats save ({@link Savings}). */
    public static final String SAVING = "saving";
    /** Signing in, served always ({@link app.unichat.api.Welcome}). */
    public static final String WELCOME = "welcome";
    /** Each window's place, and every chat's draft ({@link app.unichat.api.WindowState}): its own, by its id. */
    public static final String WINDOW = "window";
    /** The session as the core runs it: its cloud, what it tells a window, its end. */
    public static final String SESSION = "session";
    /** What each window shows around its list ({@link app.unichat.api.Bars}): its own, by its id. */
    public static final String BARS = "bars";
    /** Each window's sign-in ({@link app.unichat.api.SignIns}), its own. */
    public static final String SIGN_INS = "signIns";
    /** Each window's settings ({@link app.unichat.api.SettingsPages}): its own, by its id. */
    public static final String SETTINGS = "settings";
    /** How each window looks ({@link app.unichat.api.Appearance}). */
    public static final String LOOK = "look";

    private CoreRoles() {}

    /** What a core serves with no session as with one: signing in, and the texts in the person's language. */
    public static Map<String, WireServer.Role> always(app.unichat.api.Welcome welcome) { return always(welcome, null); }

    /** The same, each window getting the welcome as {@code perWindow} gives it (its own listeners). */
    public static Map<String, WireServer.Role> always(app.unichat.api.Welcome welcome,
                                                      java.util.function.@org.jspecify.annotations.Nullable Function<String, Object> perWindow) {
        Map<String, WireServer.Role> roles = new LinkedHashMap<>();
        roles.put(WELCOME, new WireServer.Role(app.unichat.api.Welcome.class, welcome, perWindow));
        roles.put(TEXTS, new WireServer.Role(Texts.class, Texts.CORE));
        return roles;
    }

    /** Any window's roles for the session {@code svc}: the same as {@link #full}, less what is never served. */
    public static Map<String, WireServer.Role> window(ChatService svc, app.unichat.service.@org.jspecify.annotations.Nullable Session session) {
        return full(svc, session);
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
        app.unichat.service.WindowStates states = app.unichat.service.WindowStates.shared();
        roles.put(WINDOW, new WireServer.Role(app.unichat.api.WindowState.class, states.of("unnamed"), states::of));
        app.unichat.service.WindowViews views = app.unichat.service.WindowViews.of(svc);
        roles.put(BARS, new WireServer.Role(app.unichat.api.Bars.class, views.bars("unnamed"), views::bars));
        roles.put(SIGN_INS, new WireServer.Role(app.unichat.api.SignIns.class, views.signIns("unnamed"), views::signIns));
        roles.put(SETTINGS, new WireServer.Role(app.unichat.api.SettingsPages.class, views.settings("unnamed"), views::settings));
        roles.put(LOOK, new WireServer.Role(app.unichat.api.Appearance.class, views.look("unnamed"), views::look));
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
