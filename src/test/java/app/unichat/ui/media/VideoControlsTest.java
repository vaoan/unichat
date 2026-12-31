package app.unichat.ui.media;

import app.unichat.WithLocale;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class VideoControlsTest {

    @Test
    void speedGoesUpAndDownTheListAndStaysAtTheEnds() {
        assertEquals(1.25, VideoControls.nextRate(1, 1));
        assertEquals(0.75, VideoControls.nextRate(1, -1));
        assertEquals(2, VideoControls.nextRate(2, 1));
        assertEquals(0.25, VideoControls.nextRate(0.25, -1));
        assertEquals(1.5, VideoControls.nextRate(1.3, 1), "from a speed not on the list, the nearest one's next");
    }

    @Test
    void speedsReadShort() {
        assertEquals("1×", VideoControls.rateLabel(1));
        assertEquals("1.5×", VideoControls.rateLabel(1.5));
        assertEquals("0.25×", VideoControls.rateLabel(0.25));
        assertEquals("2×", VideoControls.rateLabel(2));
    }

    /** A frame step forward on its way: done once past where it began, playing again, or at the end. */
    @Test
    void aStepForwardIsDoneOncePastWhereItBegan() {
        assertEquals(VideoControls.Step.DONE, VideoControls.step(15.03, 15.06, 15.04, 15.03, 0, 30, false));
        assertEquals(VideoControls.Step.DONE, VideoControls.step(15.03, 15.06, 15.0, 15.0, 0, 30, true), "it plays again");
        assertEquals(VideoControls.Step.DONE, VideoControls.step(29.99, 30, 29.0, 29.5, 0, 30, false), "at the end");
    }

    /**
     * It asks further only once its last seek landed: a paused seek that takes longer than a pulse piled up a frame each
     * pulse, and "." jumped several frames.
     */
    @Test
    void aStepForwardAsksFurtherOnlyOnceItsSeekLanded() {
        assertEquals(VideoControls.Step.WAIT, VideoControls.step(15.03, 15.06, 15.03, 15.03, 0, 30, false), "not landed yet");
        assertEquals(VideoControls.Step.FURTHER, VideoControls.step(15.03, 15.06, 15.0, 15.03, 1, 30, false),
                "landed behind (a key frame): further");
        assertEquals(VideoControls.Step.FURTHER, VideoControls.step(15.03, 15.1, 15.0, 15.0, VideoControls.PATIENCE, 30, false),
                "landed on the same key frame again: the time stayed, so it's taken as landed");
    }

    @Test
    void seekingStaysInsideTheVideo() {
        assertEquals(0, VideoControls.clamp(-3, 60));
        assertEquals(60, VideoControls.clamp(75, 60));
        assertEquals(75, VideoControls.clamp(75, Double.NaN), "length not known yet");
    }

    @Test
    void aFrameIsNamedAfterTheVideoAndTheMoment() {
        assertEquals("clip-1m05s.png", VideoControls.frameName("clip.mp4", 65.4));
        assertEquals("video-0m00s.png", VideoControls.frameName(null, 0));
        assertEquals("a_b-0m03s.png", VideoControls.frameName("a/b", 3));
        assertEquals("clipgnp-0m03s.png", VideoControls.frameName("clip\u202Egnp.mp4", 3), "cleaned as saved files are");
        assertEquals("video-0m03s.png", VideoControls.frameName(".mp4", 3), "never a hidden file");
    }

    /** A Persian computer formats numbers in its own digits by default: a file name keeps 0-9. */
    @Test
    void aFramesNameHasTheSameDigitsInAnyLanguage() {
        assertEquals("clip-1m05s.png", WithLocale.get(WithLocale.PERSIAN, () -> VideoControls.frameName("clip.mp4", 65.4)));
    }
}
