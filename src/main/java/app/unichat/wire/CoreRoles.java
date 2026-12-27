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
    /** Where a window's files to send go: the session's upload queue ({@link app.unichat.service.FileSending}). */
    public static final String SENDING = "sending";
    /** Signing in, served always ({@link app.unichat.api.Welcome}). */
    public static final String WELCOME = "welcome";
    /** Each window's place, and every chat's draft ({@link app.unichat.api.WindowState}): its own, by its id. */
    public static final String WINDOW = "window";
    /** The session as the core runs it: its cloud, what it tells a window, its end. */
    public static final String SESSION = "session";
    /** What each window shows around its list ({@link app.unichat.api.Bars}): its own, by its id. */
    public static final String BARS = "bars";
    /** Each window's chat list as the core draws it ({@link app.unichat.api.ChatList}): its own, by its id. */
    public static final String CHAT_LIST = "chatList";
    /** Each window's new chat sheet ({@link app.unichat.api.NewChat}): its own, by its id. */
    public static final String NEW_CHAT = "newChat";
    /** Each window's "Load older chats" ({@link app.unichat.api.LoadOlderChats}): its own, by its id. */
    public static final String LOAD_OLDER = "loadOlder";
    /** Each window's sign-in ({@link app.unichat.api.SignIns}), its own. */
    public static final String SIGN_INS = "signIns";
    /** Each window's settings ({@link app.unichat.api.SettingsPages}): its own, by its id. */
    public static final String SETTINGS = "settings";
    /** How each window looks ({@link app.unichat.api.Appearance}). */
    public static final String LOOK = "look";
    /** Each window's command bar, and what a key's action does in the core ({@link app.unichat.api.Commands}): its own. */
    public static final String COMMANDS = "commands";
    /** Each window's message box ({@link app.unichat.api.MessageBox}): its own, by its id. */
    public static final String MESSAGE_BOX = "messageBox";
    /** Each window's AI around its box ({@link app.unichat.api.Writing}): its own, by its id. */
    public static final String WRITING = "writing";
    /** Each window's forwarding, deleting and capture sending ({@link app.unichat.api.Forwards}): its own, by its id. */
    public static final String FORWARDS = "forwards";
    /** Each window's emoji, stickers and GIFs ({@link app.unichat.api.Picks}): its own, by its id. */
    public static final String PICKS = "picks";
    /** Each window's open chat as the core draws it ({@link app.unichat.api.Timeline}): its own, by its id. */
    public static final String TIMELINE = "timeline";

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

    /**
     * A role each window has its own of: {@code part} of {@code svc}'s views for it, only that part, from the views as
     * they are when it asks (a test starts them anew; a session ended gives views that start nothing).
     */
    private static <T> WireServer.Role perWindow(Class<T> type, ChatService svc,
                                                 java.util.function.BiFunction<app.unichat.service.WindowViews, String, T> part) {
        return new WireServer.Role(type, part.apply(app.unichat.service.WindowViews.of(svc), "unnamed"),
                window -> {
                    app.unichat.service.WindowViews views = app.unichat.service.WindowViews.of(svc);
                    // The Java window in its own program (its id reserved: a page can't take it) holds what it's served.
                    if (app.unichat.service.JavaWindowOpener.ID.equals(window)) views.hold(window);
                    return part.apply(views, window);
                });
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
        roles.put(SENDING, new WireServer.Role(app.unichat.service.FileSending.class, app.unichat.service.FileSendings.queueOf(svc)));
        // Each window's own, from the session's views as they are when it asks (a test starts them anew), only the part asked.
        roles.put(WINDOW, perWindow(app.unichat.api.WindowState.class, svc, app.unichat.service.WindowViews::place));
        roles.put(BARS, perWindow(app.unichat.api.Bars.class, svc, app.unichat.service.WindowViews::bars));
        roles.put(CHAT_LIST, perWindow(app.unichat.api.ChatList.class, svc, app.unichat.service.WindowViews::list));
        roles.put(NEW_CHAT, perWindow(app.unichat.api.NewChat.class, svc, app.unichat.service.WindowViews::newChat));
        roles.put(LOAD_OLDER, perWindow(app.unichat.api.LoadOlderChats.class, svc, app.unichat.service.WindowViews::older));
        roles.put(SIGN_INS, perWindow(app.unichat.api.SignIns.class, svc, app.unichat.service.WindowViews::signIns));
        roles.put(SETTINGS, perWindow(app.unichat.api.SettingsPages.class, svc, app.unichat.service.WindowViews::settings));
        roles.put(LOOK, perWindow(app.unichat.api.Appearance.class, svc, app.unichat.service.WindowViews::look));
        roles.put(COMMANDS, perWindow(app.unichat.api.Commands.class, svc, app.unichat.service.WindowViews::commands));
        roles.put(MESSAGE_BOX, perWindow(app.unichat.api.MessageBox.class, svc, (v, w) -> v.composing().box(w)));
        roles.put(WRITING, perWindow(app.unichat.api.Writing.class, svc, (v, w) -> v.composing().writing(w)));
        roles.put(FORWARDS, perWindow(app.unichat.api.Forwards.class, svc, (v, w) -> v.composing().forwards(w)));
        roles.put(PICKS, perWindow(app.unichat.api.Picks.class, svc, (v, w) -> v.composing().picks(w)));
        roles.put(TIMELINE, perWindow(app.unichat.api.Timeline.class, svc, app.unichat.service.WindowViews::timeline));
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
