package app.unichat.ui.emoji;

import app.unichat.ui.FxWait;
import javafx.application.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The joined emoji met in messages are strangers' text: anyone can send thousands of different ones (an emoji, a joiner,
 * any other emoji), and each was measured and kept, its picture too, for as long as the window ran.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class EmojiArtKeptUiTest {
    @Test
    void thousandsOfDifferentJoinedEmojiKeepOnlyTheMostRecent() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        int sent = EmojiArt.KEPT * 3;
        FxWait.fx(() -> {
            for (int i = 0; i < sent; i++) {
                // 👍, then two more pictographs, each after a zero-width joiner: one character to a reader, a different one each time.
                var _ = EmojiArt.segments("ok 👍\u200D" + Character.toString(0x1F300 + i % 0x300) + "\u200D" + Character.toString(0x1F900 + i / 0x300));
            }
            return null;
        });
        int met = FxWait.fx(EmojiArt::metCount);
        assertTrue(met <= EmojiArt.KEPT, met + " kept of " + sent);
    }
}
