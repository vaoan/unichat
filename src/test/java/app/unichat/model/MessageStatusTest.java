package app.unichat.model;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MessageStatusTest {

    /** One rule for every part that asks it (actions, the box, autosave, kept texts, the bridge's answer). */
    @Test
    void onlyWhatIsNeitherGoingNorFailedIsOnTheServer() {
        EnumSet<MessageStatus> on = EnumSet.noneOf(MessageStatus.class);
        for (MessageStatus s : MessageStatus.values()) if (s.onServer()) on.add(s);
        assertEquals(EnumSet.of(MessageStatus.SENT, MessageStatus.DELIVERED, MessageStatus.READ), on);
    }
}
