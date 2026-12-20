package app.unichat.video;

import app.unichat.api.GifConversion;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Conversor as the window sees it: the same settings the conversions read. */
class GifVideosRoleTest {
    @AfterEach
    void back() {
        for (String k : new String[] {"video.gifVideosAsGif", "video.gifLongestSeconds", "video.gifMaxMb", "video.gifLargestSide"}) Settings.get().clear(k);
    }

    @Test
    void eachChoiceIsTheOneTheConversionsRead() {
        GifConversion g = GifVideos.ROLE;
        g.setOn(false);
        assertFalse(GifVideos.on());
        g.setOn(true);
        assertTrue(g.on());
        g.setLongestSeconds(15);
        assertEquals(15, GifVideos.longestSeconds());
        g.setMaxMb(25);
        assertEquals(25L << 20, GifVideos.maxBytes());
        g.setLargestSide(480);
        assertEquals(480, g.largestSide());
        assertEquals(GifConversion.LONGEST_CHOICES, GifVideos.LONGEST_CHOICES);
    }

    @Test
    void aGifThatCameAsAVideoIsToldApart() {
        Message plain = new Message("m", "c", "s", null, false, java.time.Instant.EPOCH);
        plain.setType(MessageType.TEXT);
        assertFalse(GifVideos.ROLE.is(plain));
        assertEquals(GifVideos.is(plain), GifVideos.ROLE.is(plain));
    }
}
