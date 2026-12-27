package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletionException;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the core says when a Discord server is archived and when its rooms are removed, in English and Spanish. */
class DiscordArchiveTextsTest {
    private final String before = I18n.locale().getLanguage();

    @AfterEach
    void back() { I18n.use(before); }

    private static Chat server(String id, String title) {
        Chat s = chat(id, Network.DISCORD, title, Instant.EPOCH);
        s.setSpace(true);
        return s;
    }

    @Test
    void archivingAWholeServerSaysWhenItsRoomsGoInBothLanguages() {
        Chat games = server("!g", "Games");
        I18n.use("en");
        assertEquals("Games archived: it brings nothing now. Its rooms leave Unichat in 7 days unless you unarchive it; its history stays on Discord.",
                DiscordArchiveTexts.archived(games, List.of(games), 7));
        assertEquals("Games archived: it brings nothing now. Its rooms leave Unichat in 1 day unless you unarchive it; its history stays on Discord.",
                DiscordArchiveTexts.archived(games, List.of(games), 1));
        I18n.use("es");
        assertEquals("Games archivado: ya no trae nada. Sus salas se quitan de Unichat en 7 días salvo que lo desarchives; su historial sigue en Discord.",
                DiscordArchiveTexts.archived(games, List.of(games), 7));
    }

    @Test
    void onlyAWholeDiscordServerSaysIt() {
        Chat games = server("!g", "Games");
        games.setSpaceChildren(List.of("!cat", "!chan"));
        Chat category = server("!cat", "Text channels");
        category.setSpaceParents(java.util.Set.of("!g"));
        Chat channel = chat("!chan", Network.DISCORD, "#general", Instant.EPOCH);
        Chat folder = server("!folder", "Discord");
        folder.setPersonalSpace(true);
        Chat forum = chat("!forum", Network.TELEGRAM, "Forum", Instant.EPOCH);
        forum.setSpace(true);
        List<Chat> all = List.of(games, category, channel, folder, forum);
        assertNull(DiscordArchiveTexts.archived(category, all, 7), "a category in one");
        assertNull(DiscordArchiveTexts.archived(channel, all, 7), "a channel");
        assertNull(DiscordArchiveTexts.archived(folder, all, 7), "the bridge's own folder");
        assertNull(DiscordArchiveTexts.archived(forum, all, 7), "another network's");
    }

    @Test
    void aLongNameIsCut() {
        Chat s = server("!g", "x".repeat(300));
        I18n.use("en");
        String said = DiscordArchiveTexts.archived(s, List.of(s), 7);
        assertTrue(said != null && !said.contains("x".repeat(DiscordArchiveTexts.NAME_MAX + 1)), said);
    }

    @Test
    void freeingSpaceAsksSaysWhatItDidAndWhyNotInBothLanguages() {
        I18n.use("en");
        assertEquals("3 archived Discord servers and their 120 rooms leave Unichat now. Their old history in Unichat is lost; it stays on Discord.",
                DiscordArchiveTexts.ask(new DiscordArchive.Archived(3, 120)));
        assertEquals("1 archived Discord server and its 40 rooms leave Unichat now. Its old history in Unichat is lost; it stays on Discord.",
                DiscordArchiveTexts.ask(new DiscordArchive.Archived(1, 40)));
        assertEquals("Archived Discord servers here: 3, with 120 rooms in all.", DiscordArchiveTexts.held(new DiscordArchive.Archived(3, 120)));
        assertEquals("No archived Discord server has rooms here.", DiscordArchiveTexts.held(new DiscordArchive.Archived(0, 0)));
        assertEquals("Removed the rooms of 3 archived servers.", DiscordArchiveTexts.freed(new DiscordArchive.Freed(3, 0)));
        assertEquals("Removed the rooms of 2 archived servers. 1 couldn't go now; it's tried again by itself.",
                DiscordArchiveTexts.freed(new DiscordArchive.Freed(2, 1)));
        assertEquals("Discord isn't connected, so nothing was removed. Try again once it is.",
                DiscordArchiveTexts.failed(new CompletionException(new DiscordArchive.NotConnected())));
        I18n.use("es");
        assertEquals("3 servidores de Discord archivados y sus 120 salas se quitan de Unichat ahora. Su historial antiguo en Unichat se pierde; sigue en Discord.",
                DiscordArchiveTexts.ask(new DiscordArchive.Archived(3, 120)));
        assertEquals("Se quitaron las salas de 1 servidor archivado.", DiscordArchiveTexts.freed(new DiscordArchive.Freed(1, 0)));
        assertEquals("Discord no está conectado, así que no se quitó nada. Inténtalo de nuevo cuando lo esté.",
                DiscordArchiveTexts.failed(new DiscordArchive.NotConnected()));
    }
}
