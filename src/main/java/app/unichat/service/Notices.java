package app.unichat.service;

import app.unichat.api.Notice;
import app.unichat.api.Preferences;
import app.unichat.api.SystemNotices;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the session tells the person, with a window open or none at all: each message's notice and voice, a reminder
 * come due, the unread count, a chat read (its notices go), and a session ended elsewhere. One notice per message: to
 * the window that had the focus last when it can show notices, otherwise to the computer ({@link SystemNotices}); none
 * when a focused window shows that chat.
 */
public final class Notices {
    private final ChatService svc;
    private final WindowStates windows;
    private final WindowSignals signals;
    private final SystemNotices system;
    private final Preferences prefs;
    /** The chats with a notice out, so reading one clears it once. */
    private final Set<String> out = new HashSet<>();
    /** The count as told last; -1 before the first. */
    private int told = -1;
    private Runnable loggedOut = () -> { };

    final ChatService.Listener listener = new ChatService.Listener() {
        @Override public void chatsChanged() { changed(); }
        @Override public void incomingMessage(Chat chat, Message m) { incoming(chat, m); }
        @Override public void reminderDue(Chat chat) { reminder(chat); }
        @Override public void connectionChanged(ConnectionState s) {
            if (s == ConnectionState.LOGGED_OUT) loggedOut.run();
        }
    };

    public Notices(ChatService svc, WindowStates windows, SystemNotices system, Preferences prefs) {
        this.svc = svc;
        this.windows = windows;
        this.signals = windows.signals();
        this.system = system;
        this.prefs = prefs;
    }

    /** From now on, starting with the count as it is; {@code whenLoggedOut}: the session ended elsewhere (revoked). */
    public void start(Runnable whenLoggedOut) {
        this.loggedOut = whenLoggedOut;
        svc.addListener(listener);
        changed();
        if (svc.connectionState() == ConnectionState.LOGGED_OUT) whenLoggedOut.run(); // ended before it was listened to
    }

    /** The session ended (signed out): nothing more is told, and the count goes. */
    public void stop() {
        svc.removeListener(listener);
        system.count(0);
        signals.tellCount(0);
    }

    private void changed() {
        List<Chat> chats = svc.chats();
        int now = UnreadCount.of(chats);
        List<String> read = new java.util.ArrayList<>();
        boolean tell;
        synchronized (this) {
            tell = now != told;
            told = now;
            if (!out.isEmpty()) {
                Map<String, Chat> byId = new HashMap<>();
                for (Chat c : chats) byId.put(c.id(), c);
                for (String id : out) {
                    Chat c = byId.get(id);
                    if (c == null || !c.isUnread()) read.add(id);
                }
                read.forEach(out::remove);
            }
        }
        if (tell) {
            system.count(now);
            signals.tellCount(now);
        }
        for (String id : read) {
            Notice n = NoticeTexts.cleared(id);
            var _ = system.show(n);
            signals.tellEveryone(n);
        }
    }

    private void incoming(Chat chat, Message m) {
        boolean shown = prefs.notificationsEnabled()
                && NotificationPolicy.shouldNotify(chat.archived(), prefs.notifyArchived(), windows.viewing(chat.id()));
        if (shown) deliver(NoticeTexts.message(chat, m, prefs.notificationPreview()));
        if (prefs.speakMessages() && (!chat.archived() || prefs.notifyArchived())) {
            system.say(NoticeTexts.spoken(chat, m, prefs.notificationPreview()));
        }
    }

    private void reminder(Chat chat) {
        deliver(NoticeTexts.reminder(chat));
        if (prefs.speakMessages()) system.say(NoticeTexts.reminderSpoken(chat));
    }

    /**
     * To the window that had the focus last when it can show it, else to the computer; one the computer can't show (a Mac
     * where the helper's notices aren't allowed) a window there draws itself, the one focused last first.
     */
    private void deliver(Notice n) {
        synchronized (this) {
            out.add(n.chatId());
        }
        @Nullable String last = windows.focusedLast();
        if (last != null && windows.canNotify(last) && signals.tellNotice(last, n)) return;
        // A message the computer can't show is never drawn in a window: a card there covered the chat being read or
        // written, and the chats' list already marks it. A reminder is (the person set it, and it would be lost).
        if (!system.show(n) && n.kind() != Notice.Kind.MESSAGE) { var _ = signals.tellSomeone(n, last); }
    }
}
