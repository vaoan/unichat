package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archiving a whole Discord server from a row's menu says, to that window, when its rooms go: the core's notice. */
class DiscordArchiveNoticeTest {
    private final Preferences prefsBefore = Core.preferences();
    private final List<WindowViews> started = new CopyOnWriteArrayList<>();
    /** What window "w" heard in the last {@link #archive}. */
    private final List<String> toasts = new CopyOnWriteArrayList<>();

    @AfterEach
    void back() {
        Core.use(prefsBefore);
        started.forEach(v -> WindowViews.forget(v.service()));
    }

    private static Chat server(String id, String title) {
        Chat s = chat(id, Network.DISCORD, title, Instant.EPOCH);
        s.setSpace(true);
        s.setPrefKey("discord:" + id);
        return s;
    }

    /** The toasts window "w" hears after archiving {@code rowId} in {@code svc}. */
    private List<String> archive(ListedService svc, String rowId) throws InterruptedException, java.util.concurrent.ExecutionException {
        WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        started.add(views);
        toasts.clear();
        views.toasts().listen("w", t -> toasts.add(t.text()));
        ChatList list = views.list("w");
        list.act(rowId, "archive", "").get();
        return toasts;
    }

    /** A service whose Discord bridge says "!g" is a whole server. */
    private static ListedService withBridge() {
        DiscordArchiveDemo bridge = new DiscordArchiveDemo();
        bridge.servers.add("!g");
        return new ListedService() {
            @Override public DiscordArchive discordArchive() { return bridge.discordArchive(); }
        };
    }

    @Test
    void aWholeServerArchivedSaysItsRoomsGoInTheDaysChosen() throws Exception {
        MemoryPreferences prefs = new MemoryPreferences(Path.of("x"));
        prefs.setDiscordArchiveDays(14);
        Core.use(prefs);
        ListedService svc = withBridge();
        Chat games = server("!g", "Games");
        svc.put(games);
        assertEquals(List.of(DiscordArchiveTexts.archived(games, 14)), archive(svc, "!g"));
        assertTrue(games.archived());
    }

    @Test
    void anArchiveThatFailedSaysNothingOfIt() {
        Core.use(new MemoryPreferences(Path.of("x")));
        DiscordArchiveDemo bridge = new DiscordArchiveDemo();
        bridge.servers.add("!g");
        ListedService svc = new ListedService() {
            @Override public DiscordArchive discordArchive() { return bridge.discordArchive(); }

            @Override public java.util.concurrent.CompletableFuture<Void> setArchived(String chatId, boolean archived) {
                return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("gone"));
            }
        };
        svc.put(server("!g", "Games"));
        assertThrows(java.util.concurrent.ExecutionException.class, () -> archive(svc, "!g"));
        assertEquals(List.of(), toasts);
    }

    @Test
    void aChannelOrAServerWithoutTheBridgeSaysNothingOfIt() throws Exception {
        Core.use(new MemoryPreferences(Path.of("x")));
        ListedService svc = withBridge();
        svc.put(chat("!c", Network.DISCORD, "#general", Instant.EPOCH));
        Chat category = server("!cat", "Text channels"); // a space the core doesn't count as a server
        svc.put(category);
        assertEquals(List.of(), archive(svc, "!c"));
        assertEquals(List.of(), archive(svc, "!cat"));
        ListedService demo = new ListedService(); // no Discord bridge: no room ever goes
        demo.put(server("!g", "Games"));
        assertEquals(List.of(), archive(demo, "!g"));
    }
}
