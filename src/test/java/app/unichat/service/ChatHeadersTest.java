package app.unichat.service;

import app.unichat.api.Timeline.Header;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** What the open chat's header says, the same in every window ({@link app.unichat.api.Timeline#header}). */
class ChatHeadersTest {
    @Test
    void underTheNameItsNetworkAccountMembersAndMuteButACaptureSaysNoneOfWhatsOnesOwn() {
        Chat c = ListedService.chat("!g", Network.WHATSAPP, "Familia", Instant.EPOCH);
        c.setGroup(true);
        c.setMuted(true);
        c.setMembers(List.of(new Member("@a", "Ana", null), new Member("@b", "Beto", null)));
        Header h = ChatHeaders.of(c, List.of(c), "+57 300");
        assertEquals("Familia", h.title());
        assertEquals("WhatsApp · +57 300 · " + I18n.t("thread.participants", 2) + " · " + I18n.t("thread.muted"), h.subtitle());
        assertEquals("WhatsApp · " + I18n.t("thread.participants", 2), h.shared(), "no phone number of one's own, no muted");
        assertNull(h.serverId());
    }

    @Test
    void aChannelNamesItsServer() {
        Chat server = ListedService.chat("!s", Network.DISCORD, "Unichat", Instant.EPOCH);
        server.setSpace(true);
        server.setSpaceChildren(List.of("!ch"));
        Chat channel = ListedService.chat("!ch", Network.DISCORD, "general", Instant.EPOCH);
        Header h = ChatHeaders.of(channel, List.of(server, channel), null);
        assertEquals("!s", h.serverId());
        assertEquals("Unichat ›", h.serverLink());
        assertEquals(I18n.t("thread.viewChannels", "Unichat"), h.serverA11y());
        assertEquals("Discord", h.subtitle());
    }
}
