package app.unichat.matrix;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which answers are kept, for how long, and how many: an expired avatar isn't asked again on every redraw. */
class GoneMediaTest {
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-30T12:00:00Z"));

    private static MatrixException expired() {
        return new MatrixException(404, "M_NOT_FOUND", "Avatar is no longer available");
    }

    private GoneMedia gone(int max) {
        return new GoneMedia(max, Duration.ofHours(6), now::get);
    }

    @Test
    void anExpiredAvatarIsAnsweredAsItWasUntilItsTimeIsUp() {
        GoneMedia gone = gone(10);
        gone.heard("mxc://a/1", new CompletionException(expired()));
        MatrixException again = gone.answer("mxc://a/1");
        assertNotNull(again);
        assertEquals(404, again.status());
        assertEquals("M_NOT_FOUND", again.errcode());
        assertTrue(MediaDownloader.gone(again), "still gone for whoever asks (autosave, the window)");
        now.set(now.get().plus(Duration.ofHours(6)));
        assertNull(gone.answer("mxc://a/1"), "asked again once its time is up");
        assertEquals(0, gone.size());
    }

    @Test
    void whatMayComeNextTimeIsNeverKept() {
        GoneMedia gone = gone(10);
        gone.heard("mxc://a/reload", new MatrixException(404, GoneMedia.RELOAD_NEEDED, "ask the phone"));
        gone.heard("mxc://a/busy", new MatrixException(502, null, "HTTP 502"));
        gone.heard("mxc://a/net", new MatrixException("reset", new IOException("reset")));
        gone.heard("mxc://a/ours", new MatrixException(0, null, "not an address it opens"));
        gone.heard("mxc://a/disk", new IOException("No space left on device"));
        assertEquals(0, gone.size());
    }

    @Test
    void atMostMaxAddressesAreKeptTheLeastAskedGoingFirst() {
        GoneMedia gone = gone(3);
        for (int i = 0; i < 3; i++) gone.heard("mxc://a/" + i, expired());
        assertNotNull(gone.answer("mxc://a/0"), "asked now: the newest");
        gone.heard("mxc://a/3", expired());
        gone.heard("mxc://a/4", expired());
        assertEquals(3, gone.size());
        assertNotNull(gone.answer("mxc://a/0"));
        assertNull(gone.answer("mxc://a/1"));
        assertNull(gone.answer("mxc://a/2"));
        assertNotNull(gone.answer("mxc://a/4"));
    }
}
