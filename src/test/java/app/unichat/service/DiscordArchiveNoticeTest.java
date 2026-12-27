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
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archiving a whole Discord server from a row's menu says, to that window, when its rooms go: the core's notice. */
class DiscordArchiveNoticeTest {
    private final Preferences prefsBefore = Core.preferences();
    private final List<WindowViews> started = new CopyOnWriteArrayList<>();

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
        List<String> toasts = new CopyOnWriteArrayList<>();
        views.toasts().listen("w", t -> toasts.add(t.text()));
        ChatList list = views.list("w");
        list.act(rowId, "archive", "").get();
        return toasts;
    }

    private static ListedService withBridge() {
        DiscordArchiveDemo bridge = new DiscordArchiveDemo();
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
        assertEquals(List.of(DiscordArchiveTexts.archived(games, List.of(games), 14)), archive(svc, "!g"));
        assertTrue(games.archived());
    }

    @Test
    void aChannelOrAServerWithoutTheBridgeSaysNothingOfIt() throws Exception {
        Core.use(new MemoryPreferences(Path.of("x")));
        ListedService svc = withBridge();
        svc.put(chat("!c", Network.DISCORD, "#general", Instant.EPOCH));
        assertEquals(List.of(), archive(svc, "!c"));
        ListedService demo = new ListedService(); // no Discord bridge: no room ever goes
        demo.put(server("!g", "Games"));
        assertEquals(List.of(), archive(demo, "!g"));
    }
}
