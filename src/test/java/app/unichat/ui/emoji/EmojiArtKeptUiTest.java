package app.unichat.ui.emoji;

import app.unichat.ui.FxWait;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The joined emoji met in messages are strangers' text: anyone can send thousands of different ones (an emoji, a joiner,
 * any other emoji), and each was measured and kept, its picture too, for as long as the window ran.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class EmojiArtKeptUiTest {
    private static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
    }

    /** 👍, then two more pictographs, each after a zero-width joiner: one character to a reader, a different one for each {@code i}. */
    private static String joined(int i) {
        return "👍\u200D" + Character.toString(0x1F300 + i % 0x300) + "\u200D" + Character.toString(0x1F900 + i / 0x300);
    }

    @Test
    void thousandsOfDifferentJoinedEmojiKeepOnlyTheMostRecent() throws Exception {
        toolkit();
        int sent = EmojiArt.KEPT * 3;
        FxWait.onFx(() -> {
            for (int i = 0; i < sent; i++) {
                var _ = EmojiArt.segments("ok " + joined(i));
            }
        });
        int met = FxWait.fx(EmojiArt::metCount);
        assertTrue(met <= EmojiArt.KEPT, met + " kept of " + sent);
        var _ = FxWait.fx(() -> EmojiArt.segments("ok 👍🏽"));
        assertTrue(FxWait.fx(() -> EmojiArt.met("👍🏽")), "the one met last is kept");
    }

    /** One character to a reader can be most of a message: an emoji and thousands of variation selectors. */
    @Test
    void anEmojiLongerThanAnyRealOneIsTextAndNeverKept() throws Exception {
        toolkit();
        String huge = "👍" + "\uFE0F".repeat(10_000);
        List<EmojiArt.Segment> segs = FxWait.fx(() -> EmojiArt.segments("ok " + huge));
        assertFalse(FxWait.fx(() -> EmojiArt.met(huge)), "neither measured nor drawn");
        for (EmojiArt.Segment s : segs) assertNull(s.picture());
        assertEquals("ok " + huge, segs.stream().map(EmojiArt.Segment::text).collect(java.util.stream.Collectors.joining()), "nothing lost");
    }
}
