package app.unichat.service;

import app.unichat.api.MemoryPreferences;
import app.unichat.api.Notice;
import app.unichat.api.SystemNotices;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Message;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The core tells the person what arrives, with or without a window: {@link Notices}. */
class NoticesTest {
    @TempDir Path dir;

    private final MockChatService svc = new MockChatService();
    private final MemoryPreferences prefs = new MemoryPreferences(Path.of("unused"));
    private final Recorder system = new Recorder();
    private WindowStates windows = new WindowStates(Path.of("unused"));
    private Notices notices = new Notices(svc, windows, system, prefs);

    @BeforeEach
    void start() {
        windows = new WindowStates(dir.resolve("windows.json"));
        notices = new Notices(svc, windows, system, prefs);
        notices.start(() -> { });
    }

    @AfterEach
    void written() {
        windows.flush(); // its writer works in the test's folder
    }

    private Chat aChat() {
        return svc.chats().stream().filter(c -> !c.archived() && !c.group() && !c.space() && !c.bridgeBot()).findFirst().orElseThrow();
    }

    private static Message from(Chat chat) {
        Message m = new Message("m-" + System.nanoTime(), chat.id(), "@them", "Them", false, Instant.now());
        m.setBody("hola");
        return m;
    }

    @Test
    void aMessageWithNoWindowReachesTheSystem() {
        Chat chat = aChat();
        notices.listener.incomingMessage(chat, from(chat));
        assertEquals(1, system.shown.size());
        Notice n = system.shown.getFirst();
        assertEquals(Notice.Kind.MESSAGE, n.kind());
        assertEquals(chat.id(), n.chatId());
        assertEquals(chat.title(), n.title());
        assertEquals("hola", n.body());
    }

    @Test
    void withoutPreviewTheBodySaysOnlyWhere() {
        prefs.setBool("notify.preview", false);
        Chat chat = aChat();
        notices.listener.incomingMessage(chat, from(chat));
        assertFalse(system.shown.getFirst().body().contains("hola"));
    }

    @Test
    void noticesTurnedOffShowNothing() {
        prefs.setBool("notify.enabled", false);
        Chat chat = aChat();
        notices.listener.incomingMessage(chat, from(chat));
        assertTrue(system.shown.isEmpty());
    }

    @Test
    void aFocusedWindowShowingTheChatLeavesItOut() {
        Chat chat = aChat();
        WindowState w = windows.of("w");
        w.open(chat.id());
        w.focus(true);
        notices.listener.incomingMessage(chat, from(chat));
        assertTrue(system.shown.isEmpty());
    }

    @Test
    void aChatOpenInAWindowWithoutTheFocusIsNotified() {
        Chat chat = aChat();
        WindowState w = windows.of("w");
        w.open(chat.id());
        w.focus(true);
        w.focus(false);
        notices.listener.incomingMessage(chat, from(chat));
        assertEquals(1, system.shown.size());
    }

    @Test
    void theLastFocusedWindowThatCanNotifyGetsItAlone() {
        Chat chat = aChat();
        WindowState w = windows.of("w");
        List<Notice> got = new CopyOnWriteArrayList<>();
        w.onNotice(got::add);
        w.canNotify(true);
        w.focus(true);
        w.focus(false);
        notices.listener.incomingMessage(chat, from(chat));
        assertEquals(1, got.size());
        assertTrue(system.shown.isEmpty());
    }

    @Test
    void aWindowThatCanNotifyButIsGoneLeavesItToTheSystem() {
        Chat chat = aChat();
        WindowState w = windows.of("w");
        w.onNotice(n -> { });
        w.canNotify(true);
        w.focus(true);
        windows.gone("w");
        notices.listener.incomingMessage(chat, from(chat));
        assertEquals(1, system.shown.size());
    }

    @Test
    void anArchivedChatIsLeftOutUnlessAsked() {
        Chat chat = aChat();
        chat.setArchived(true);
        notices.listener.incomingMessage(chat, from(chat));
        assertTrue(system.shown.isEmpty());
        prefs.setBool(app.unichat.api.Preferences.NOTIFY_ARCHIVED, true);
        notices.listener.incomingMessage(chat, from(chat));
        assertEquals(1, system.shown.size());
    }

    @Test
    void theCountReachesTheSystemAndEveryWindow() {
        long unread = svc.chats().stream().filter(UnreadCount::inboxUnread).count();
        assertEquals((int) unread, system.count);
        List<Integer> heard = new CopyOnWriteArrayList<>();
        windows.of("w").onCount(heard::add);
        assertEquals(List.of((int) unread), heard, "a window listening late hears the count as it is");
        Chat chat = svc.chats().stream().filter(c -> !UnreadCount.inboxUnread(c) && !c.archived() && !c.space()
                && !c.muted() && !c.lowPriority() && !c.bridgeBot()).findFirst().orElseThrow();
        chat.setUnreadCount(3);
        notices.listener.chatsChanged();
        assertEquals((int) unread + 1, system.count);
        assertEquals((int) unread + 1, heard.getLast());
    }

    @Test
    void readingAChatClearsItsNotices() {
        Chat chat = aChat();
        chat.setUnreadCount(1);
        List<Notice> heard = new CopyOnWriteArrayList<>();
        windows.of("w").onNotice(heard::add);
        notices.listener.incomingMessage(chat, from(chat));
        chat.setUnreadCount(0);
        chat.setMarkedUnread(false);
        notices.listener.chatsChanged();
        assertEquals(Notice.Kind.CLEAR, system.shown.getLast().kind());
        assertEquals(chat.id(), system.shown.getLast().chatId());
        assertEquals(Notice.Kind.CLEAR, heard.getLast().kind());
        int before = system.shown.size();
        notices.listener.chatsChanged();
        assertEquals(before, system.shown.size(), "cleared once");
    }

    @Test
    void speechFollowsTheSetting() {
        Chat chat = aChat();
        Message m = from(chat);
        notices.listener.incomingMessage(chat, m);
        assertTrue(system.said.isEmpty());
        prefs.setBool("a11y.speak", true);
        notices.listener.incomingMessage(chat, m);
        assertEquals(List.of(NoticeTexts.spoken(chat, m, true)), system.said);
    }

    @Test
    void aReminderIsShownAndSpoken() {
        prefs.setBool("a11y.speak", true);
        Chat chat = aChat();
        notices.listener.reminderDue(chat);
        assertEquals(Notice.Kind.REMINDER, system.shown.getFirst().kind());
        assertEquals(chat.title(), system.shown.getFirst().body());
        assertEquals(1, system.said.size());
    }

    @Test
    void aLoggedOutSessionIsSignedOut() {
        AtomicBoolean out = new AtomicBoolean();
        Notices n = new Notices(svc, windows, system, prefs);
        n.start(() -> out.set(true));
        n.listener.connectionChanged(ConnectionState.LOGGED_OUT);
        assertTrue(out.get());
        n.stop();
    }

    /**
     * A reminder the computer can't show (a Mac where the helper's notices aren't allowed): a window there draws it, the
     * one focused last first, though it doesn't show notices otherwise. The person set it, and it would be lost.
     */
    @Test
    void aReminderTheComputerCantShowIsDrawnByAWindow() {
        system.canShow = false;
        List<Notice> other = new CopyOnWriteArrayList<>();
        List<Notice> java = new CopyOnWriteArrayList<>();
        windows.of("web").onNotice(other::add);
        WindowState w = windows.of("java");
        w.onNotice(java::add);
        w.focus(true);
        w.focus(false);
        notices.listener.reminderDue(aChat());
        assertEquals(1, system.shown.size(), "the computer was asked first");
        assertEquals(1, java.size(), "the window focused last draws it");
        assertEquals(List.of(), other, "one notice, never two");
    }

    /**
     * A message the computer can't show is never drawn by a window: a card over the chat the person is in hid what they
     * were reading or writing (2026-12-29). The chats' list already marks what's new.
     */
    @Test
    void aMessageTheComputerCantShowIsNoWindows() {
        system.canShow = false;
        List<Notice> drawn = new CopyOnWriteArrayList<>();
        WindowState w = windows.of("java");
        w.onNotice(drawn::add);
        w.focus(true);
        Chat chat = aChat();
        notices.listener.incomingMessage(chat, from(chat));
        assertEquals(1, system.shown.size(), "the computer was asked");
        assertEquals(List.of(), drawn);
    }

    @Test
    void aNoticeTheComputerShowsIsNoWindows() {
        List<Notice> java = new CopyOnWriteArrayList<>();
        windows.of("java").onNotice(java::add);
        Chat chat = aChat();
        notices.listener.incomingMessage(chat, from(chat));
        assertEquals(1, system.shown.size());
        assertEquals(List.of(), java);
    }

    /** The system's side, as told. */
    static final class Recorder implements SystemNotices {
        final List<Notice> shown = new CopyOnWriteArrayList<>();
        final List<String> said = new CopyOnWriteArrayList<>();
        volatile int count = -1;
        /** Whether the computer can show a notice (a Mac whose helper's notices aren't allowed can't). */
        volatile boolean canShow = true;

        @Override public boolean show(Notice n) {
            shown.add(n);
            return canShow;
        }
        @Override public void count(int unread) { count = unread; }
        @Override public void say(String text) { said.add(text); }
    }
}
