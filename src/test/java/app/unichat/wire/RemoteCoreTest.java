package app.unichat.wire;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.model.Chat;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The app's own window over the wire: the whole service and each of the core's roles, as they are in one program. */
class RemoteCoreTest {
    @Test
    void aChatAskedThroughTheWireIsTheCoresAsItIsNow() throws Exception {
        MockChatService svc = new MockChatService();
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            ChatService remote = core.chat();
            Chat here = svc.chats().getFirst();
            Chat there = Present.of(remote.chat(here.id()));
            assertEquals(here.id(), there.id());
            assertEquals(here.title(), there.title());
            assertEquals(here.network(), there.network());
            assertEquals(here.favorite(), there.favorite());
            assertEquals(here.unreadCount(), there.unreadCount());
            assertEquals(svc.chats().size(), remote.chats().size());
            for (Chat c : svc.chats()) {
                Chat r = Present.of(remote.chat(c.id()));
                assertEquals(List.of(c.favorite(), c.archived(), c.muted(), c.group(), c.isUnread(), c.lowPriority()),
                        List.of(r.favorite(), r.archived(), r.muted(), r.group(), r.isUnread(), r.lowPriority()), c.id());
            }
            assertEquals(svc.messages(here.id()).size(), remote.messages(here.id()).size());
        }
    }

    /** The open chat as the core draws it reaches a window in another process: its rows, trees, header and menus. */
    @Test
    void theOpenChatsTimelineIsServedOverTheWire() throws Exception {
        MockChatService svc = new MockChatService();
        svc.noAutoReplies();
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            app.unichat.api.Timeline remote = core.windowRoles().timeline();
            Chat chat = svc.chats().getFirst();
            List<app.unichat.api.Timeline.Row> rows = remote.rows(chat.id(), List.of());
            List<app.unichat.api.Timeline.MessageRow> messages = rows.stream()
                    .filter(r -> r instanceof app.unichat.api.Timeline.MessageRow).map(r -> (app.unichat.api.Timeline.MessageRow) r).toList();
            assertEquals(svc.messages(chat.id()).stream().map(app.unichat.model.Message::id).toList(),
                    messages.stream().map(r -> r.message().id()).toList(), "every message, in order");
            assertTrue(messages.stream().allMatch(r -> r.message().html() == null), "never a message's HTML, only its tree");
            app.unichat.api.Timeline.MessageRow last = messages.getLast();
            assertEquals(last.content(), app.unichat.service.MessageContents.of(svc.messages(chat.id()).getLast(), last.content().ownMedia()),
                    "the core's tree of it");
            assertEquals(chat.title(), Present.of(remote.header(chat.id())).title());
            assertFalse(remote.menu(chat.id(), last.message().id(), app.unichat.api.Timeline.Asking.NONE).isEmpty(), "its menu");
        }
    }

    @Test
    void theWindowAsksWhetherItIsTheDemoAndNeverLooksAtTheClass() throws Exception {
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            assertTrue(core.chat().demo(), "the made-up chats, said by the core");
        }
    }

    /**
     * A window's files to send go to the core's queue (the one every window's task bars show), and they go on going up
     * once the window lets its core go.
     */
    @Test
    void theWindowsFilesGoToTheCoresQueueAndOutliveTheWindow(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.util.concurrent.CompletableFuture<Void> going = new java.util.concurrent.CompletableFuture<>();
        MockChatService svc = new MockChatService() {
            @Override
            public java.util.concurrent.CompletableFuture<Void> sendQueuedFile(String chatId, java.nio.file.Path file,
                    @org.jspecify.annotations.Nullable String replyToId, app.unichat.service.SendAs as, java.util.function.DoubleConsumer progress) {
                return going;
            }
        };
        java.nio.file.Path file = java.nio.file.Files.writeString(dir.resolve("nota.txt"), "hola");
        try (WireServer server = WireServer.start(CoreRoles.full(svc))) {
            RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token())); // NOPMD: CloseResource, closing it is a step tested
            app.unichat.service.FileSendings.of(core.chat()).addAll(List.of(
                    new app.unichat.service.UploadQueue.Upload("!family:demo", file, null, app.unichat.service.SendAs.DOCUMENT)));
            app.unichat.service.UploadQueue queue = app.unichat.service.UploadQueue.of(svc);
            assertEquals(file, Present.of(queue.status().current()).file(), "the core's queue has it");
            core.close();
            assertFalse(queue.stopped(), "the window gone, the core's batch goes on");
            queue.cancel();
            going.complete(null);
        } finally {
            app.unichat.service.UploadQueue.forget(svc);
        }
    }

    /** What a session can do besides chats (older chats, its bridges) is asked for: through the wire it's a role too. */
    @Test
    void theWindowAsksForWhatTheSessionCanDoAndGetsTheCoresOwn() throws Exception {
        for (var svc : List.of(new app.unichat.service.DemoOlderChats(), new app.unichat.service.BridgeDemo(), new MockChatService())) {
            try (WireServer server = WireServer.start(CoreRoles.full(svc));
                 RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
                ChatService remote = core.chat();
                assertEquals(svc instanceof app.unichat.service.OlderChats, remote.olderChats() != null, svc.getClass().getSimpleName());
                assertEquals(svc instanceof app.unichat.service.BridgeAccess, remote.bridgeAccess() != null, svc.getClass().getSimpleName());
            }
        }
        var older = new app.unichat.service.DemoOlderChats();
        try (WireServer server = WireServer.start(CoreRoles.full(older));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            var remote = Present.of(core.chat().olderChats());
            var all = java.util.EnumSet.allOf(app.unichat.model.Network.class);
            assertEquals(older.plans(all), remote.plans(all), "called there");
        }
    }

    /** The core telling a sticker set changed reaches a window in another process through its chat listener. */
    @Test
    void aStickerSetThatChangedIsToldToAWindowOverTheWire() throws Exception {
        List<ChatService.Listener> there = new java.util.concurrent.CopyOnWriteArrayList<>();
        MockChatService svc = new MockChatService() {
            @Override public void addListener(Listener l) {
                super.addListener(l);
                there.add(l);
            }
        };
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            ChatService remote = core.chat();
            java.util.concurrent.CompletableFuture<String> heard = new java.util.concurrent.CompletableFuture<>();
            remote.addListener(new ChatService.Listener() {
                @Override public void stickerPackChanged(String url) { heard.complete(url); }
            });
            there.forEach(l -> l.stickerPackChanged("https://t.me/addstickers/Vaoan")); // what the core tells every listener
            assertEquals("https://t.me/addstickers/Vaoan", heard.get());
        } finally {
            svc.stop();
        }
    }

    @Test
    void whatTheWindowChangesReachesTheCore() throws Exception {
        MockChatService svc = new MockChatService();
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            ChatService remote = core.chat();
            String id = "!family:demo";
            remote.setFavorite(id, true).get();
            assertTrue(Present.of(svc.chat(id)).favorite());
        }
    }

    @Test
    void everyRoleOfTheCoreIsTheCoresThroughTheWire() throws Exception {
        double scale = Core.preferences().fontScale();
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            assertTrue(Proxy.isProxyClass(core.chat().getClass()));
            assertTrue(Proxy.isProxyClass(Core.preferences().getClass()));
            assertEquals(scale, Core.preferences().fontScale());
            // Beside the getters: chat, texts, saving, sending, and each of a window's own roles (its place, bars, list, sign-ins…).
            int windows = app.unichat.api.WindowRoles.class.getRecordComponents().length;
            assertEquals(CoreRoles.coreGetters().size() + 4 + windows, CoreRoles.full(new MockChatService()).size());
        }
    }

    /** The session runs in the core and a window watches it from the other side: what it tells comes over, and it ends it. */
    @Test
    void theWindowWatchesTheSessionAndEndsIt() throws Exception {
        Watched session = new Watched();
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService(), session));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            app.unichat.service.Session remote = core.session();
            java.util.concurrent.CompletableFuture<String> toast = new java.util.concurrent.CompletableFuture<>();
            remote.onShown(new app.unichat.service.Session.Shown() {
                @Override public void toast(String line) { toast.complete(line); }
            });
            Present.of(session.shown).toast("hola");
            assertEquals("hola", toast.get());
            assertNull(remote.cloud(), "the demo's: none");
            remote.logout().get();
            assertTrue(session.ended, "ended in the core");
        }
    }

    /** A session the test watches from the core's side. */
    static final class Watched implements app.unichat.service.Session {
        volatile app.unichat.service.Session.@org.jspecify.annotations.Nullable Shown shown;
        volatile boolean ended;

        @Override public app.unichat.api.@org.jspecify.annotations.Nullable CloudSync cloud() { return null; }

        @Override public void onShown(app.unichat.service.Session.@org.jspecify.annotations.Nullable Shown s) { shown = s; }

        @Override public java.util.concurrent.CompletableFuture<Void> logout() {
            ended = true;
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }

        @Override public void stop() { /* nothing runs */ }
    }

    /** The core gone (killed, crashed), the window hears it, to tell the person and close. */
    @Test
    void theWindowHearsItsCoreGo() throws Exception {
        WireServer server = WireServer.start(CoreRoles.full(new MockChatService()));
        try (RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            java.util.concurrent.CompletableFuture<Void> lost = new java.util.concurrent.CompletableFuture<>();
            core.onLost(() -> lost.complete(null));
            server.close();
            lost.get();
        }
    }

    /** A window closed gives back what it answered for its service (what it saves, where its files go): it holds nothing more. */
    @Test
    void aClosedCoreLetsGoOfItsServiceInTheHooksItSet() throws Exception {
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()))) {
            java.lang.ref.WeakReference<ChatService> closed = usedAndClosed(server);
            assertTrue(app.unichat.Collected.collected(closed), "the closed window's service is held by no hook");
        }
    }

    private static java.lang.ref.WeakReference<ChatService> usedAndClosed(WireServer server) throws java.io.IOException {
        RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token())); // NOPMD: CloseResource, closed below: the step tested
        java.lang.ref.WeakReference<ChatService> chat = new java.lang.ref.WeakReference<>(core.chat());
        core.close();
        return chat;
    }

    @Test
    void aWindowThatStopsSpeakingToTheCorePutsTheCoresRolesBack() throws Exception {
        var before = Core.preferences();
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            assertTrue(Proxy.isProxyClass(Core.preferences().getClass()), "the core's, through the wire");
            assertNotNull(core.chat());
        }
        assertEquals(before, Core.preferences(), "none left speaking through a connection closed");
    }

    /** The keys come over as the data a window keeps, and a change of Enter's setting is told; the command bar is the core's. */
    @Test
    void theKeysAndTheCommandBarAreTheCoresOverTheWire(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        MockChatService svc = new MockChatService();
        app.unichat.api.Preferences prefs = new app.unichat.api.MemoryPreferences(dir); // the served keys' own, whatever core the run has
        app.unichat.service.KeyMap keys = new app.unichat.service.KeyMap(app.unichat.support.Os.mac(), () -> prefs);
        Core.use(keys);
        app.unichat.api.KeyBindings mine = keys.bindings();
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             RemoteCore core = RemoteCore.use(WireClient.connect(server.address(), server.token()))) {
            assertTrue(Proxy.isProxyClass(Core.keys().getClass()));
            assertEquals(mine, Core.keys().bindings(), "every binding with its keys, zones and flags");
            java.util.concurrent.CompletableFuture<Void> told = new java.util.concurrent.CompletableFuture<>();
            Runnable heard = () -> told.complete(null);
            Core.keys().addChangeListener(heard);
            prefs.setSendOnEnter(!prefs.sendOnEnter());
            told.get();
            Core.keys().removeChangeListener(heard);
            List<app.unichat.api.Commands.Offer> offers = core.windowRoles().commands().find("");
            app.unichat.api.Commands.Offer first = offers.getFirst();
            assertEquals(Present.of(svc.chat(Present.of(first.chatId()))).title(), Present.of(first.chat()).title(), "a chat comes whole");
            assertTrue(offers.stream().anyMatch(o -> o.action() == app.unichat.api.KeyAction.NEW_CHAT));
        }
    }
}
