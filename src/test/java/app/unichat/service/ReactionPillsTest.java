package app.unichat.service;

import app.unichat.api.Timeline.Pill;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The reactions under a message, as every window shows them ({@link app.unichat.api.Timeline#reactions}). */
class ReactionPillsTest {
    @Test
    void eachSaysWhoGaveItYouAmongThemAndHowMany() {
        Chat c = ListedService.chat("!g", Network.WHATSAPP, "Familia", Instant.EPOCH);
        c.setMembers(List.of(new Member("@ana", "Ana", null)));
        Message m = new Message("$1", "!g", "@ana", "Ana", false, Instant.EPOCH);
        m.addReaction("👍", "@ana");
        m.addReaction("👍", "@me");
        m.addReaction("😂", "@nadie");
        List<Pill> pills = ReactionPills.of(m, c, "@me");
        assertEquals(2, pills.size());
        Pill like = pills.get(0);
        assertEquals("👍", like.reaction());
        assertEquals(2, like.count());
        assertEquals("2", like.countText(), "how many, beside it");
        assertTrue(like.mine());
        assertEquals("Ana, " + I18n.t("common.you"), like.who(), "names, you as you");
        assertEquals(I18n.t("message.reactionMine", m.reactionLabel("👍"), 2), like.a11y());
        Pill laugh = pills.get(1);
        assertFalse(laugh.mine());
        assertEquals("@nadie", laugh.who(), "one not in the chat by their id");
        assertEquals("", laugh.countText(), "one alone shows no number");
    }
}
