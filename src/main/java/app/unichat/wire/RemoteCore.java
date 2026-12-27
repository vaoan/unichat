package app.unichat.wire;

import app.unichat.api.Core;
import app.unichat.service.ChatService;
import app.unichat.service.Saving;
import app.unichat.service.Session;

import java.lang.reflect.Method;

/**
 * A window's side of {@link CoreRoles#full}: every role of {@link Core} set to the core's, called through the wire, and
 * the session's service and what it saves as the window holds them.
 */
public final class RemoteCore implements AutoCloseable {
    private final ChatService chat;
    private final Saving saving;
    private final Session session;
    private final WireClient client;
    /** What {@link #use} answered for its service, given back on closing. */
    private volatile Runnable giveBack = () -> { };

    private RemoteCore(WireClient client, ChatService chat, Saving saving, Session session) {
        this.client = client;
        this.chat = chat;
        this.saving = saving;
        this.session = session;
    }

    /** Sets {@link Core}'s roles to the core's behind {@code client}, and gives the session's service and saving. */
    public static RemoteCore use(WireClient client) {
        java.util.Map<Method, Object> before = new java.util.LinkedHashMap<>();
        for (Method getter : CoreRoles.coreGetters()) {
            try {
                before.put(getter, getter.invoke(null));
                Core.class.getMethod("use", getter.getReturnType()).invoke(null, client.role(getter.getName(), getter.getReturnType()));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Core.use(" + getter.getReturnType().getSimpleName() + ")", e);
            }
        }
        RemoteCore core = new RemoteCore(client, client.role(CoreRoles.CHAT, ChatService.class), client.role(CoreRoles.SAVING, Saving.class),
                client.role(CoreRoles.SESSION, Session.class));
        // What the window's service saves is the core's, through the wire, and its files to send go to the core's queue
        // (which every window's task bars show); any other service's as before. Given back when it closes.
        Runnable saves = app.unichat.service.Savings.answer(core.chat, core.saving);
        Runnable sends = app.unichat.service.FileSendings.answer(core.chat,
                client.role(CoreRoles.SENDING, app.unichat.service.FileSending.class));
        core.giveBack = () -> {
            saves.run();
            sends.run();
            putBack(before); // the core's roles as they were: none speaks through a connection closed
        };
        return core;
    }

    private static void putBack(java.util.Map<Method, Object> before) {
        before.forEach((getter, was) -> {
            try {
                Core.class.getMethod("use", getter.getReturnType()).invoke(null, was);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Core.use(" + getter.getReturnType().getSimpleName() + ")", e);
            }
        });
    }

    /** The session's service, called through the wire. */
    public ChatService chat() { return chat; }

    /** What the session's chats save, called through the wire. */
    public Saving saving() { return saving; }

    /** Tells {@code r} when the core goes while the window speaks to it (not when the window closes it). */
    public void onLost(Runnable r) { client.onLost(r); }

    /**
     * The window stops speaking to the core: what it answered for its service is given back (nothing keeps it), the
     * connection ends, the core goes on (its batch of files too).
     */
    @Override
    public void close() {
        giveBack.run();
        client.close();
    }

    /** Signing in, served by a core with no session as with one. */
    public app.unichat.api.Welcome welcome() { return client.role(CoreRoles.WELCOME, app.unichat.api.Welcome.class); }

    /** This window's place in the core (where it is, drafts, where each chat was read), called through the wire. */
    public app.unichat.api.WindowState window() { return client.role(CoreRoles.WINDOW, app.unichat.api.WindowState.class); }

    /** This window's own roles in the core (its place, its bars, its chat list, its sign-in, its new chat, its older chats), called through the wire. */
    public app.unichat.api.WindowRoles windowRoles() { return windowRoles(client); }

    /** The roles of the window {@code client} speaks for, called through it. */
    public static app.unichat.api.WindowRoles windowRoles(WireClient client) {
        return new app.unichat.api.WindowRoles(client.role(CoreRoles.WINDOW, app.unichat.api.WindowState.class),
                client.role(CoreRoles.BARS, app.unichat.api.Bars.class),
                client.role(CoreRoles.CHAT_LIST, app.unichat.api.ChatList.class),
                client.role(CoreRoles.SETTINGS, app.unichat.api.SettingsPages.class),
                client.role(CoreRoles.LOOK, app.unichat.api.Appearance.class),
                client.role(CoreRoles.SIGN_INS, app.unichat.api.SignIns.class),
                client.role(CoreRoles.NEW_CHAT, app.unichat.api.NewChat.class),
                client.role(CoreRoles.LOAD_OLDER, app.unichat.api.LoadOlderChats.class),
                client.role(CoreRoles.COMMANDS, app.unichat.api.Commands.class),
                client.role(CoreRoles.TIMELINE, app.unichat.api.Timeline.class),
                client.role(CoreRoles.MESSAGE_BOX, app.unichat.api.MessageBox.class),
                client.role(CoreRoles.WRITING, app.unichat.api.Writing.class),
                client.role(CoreRoles.FORWARDS, app.unichat.api.Forwards.class),
                client.role(CoreRoles.PICKS, app.unichat.api.Picks.class));
    }

    /** The session as the core runs it, called through the wire (served by {@link CoreRoles#full(ChatService, Session)}). */
    public Session session() { return session; }
}
