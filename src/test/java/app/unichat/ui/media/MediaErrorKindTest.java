package app.unichat.ui.media;

import javafx.scene.media.MediaException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a player's failure says in the log: its kind and the platform's codes, never the text naming the file. */
class MediaErrorKindTest {
    @Test
    void thePlatformsCodesAreSaidAndTheFileNever() {
        assertEquals("UNKNOWN ERROR_MEDIA_INVALID 0x80004005", MediaPlayers.kind(MediaException.Type.UNKNOWN,
                "[com.sun.media.jfxmediaimpl.NativeMediaPlayer@1] ERROR_MEDIA_INVALID: hr=0x80004005 file:///C:/Users/ana/clip.mp4"));
        assertEquals("MEDIA_CORRUPTED", MediaPlayers.kind(MediaException.Type.MEDIA_CORRUPTED, "file:///home/ana/secret-name.mp4"));
        assertEquals("UNKNOWN", MediaPlayers.kind(MediaException.Type.UNKNOWN, null));
        assertEquals("UNKNOWN ERROR_MEDIA_INVALID", MediaPlayers.kind(MediaException.Type.UNKNOWN, "ERROR_MEDIA_INVALID ERROR_MEDIA_INVALID"),
                "each code once");
        assertEquals("UNKNOWN", MediaPlayers.kind(MediaException.Type.UNKNOWN, "file:///C:/ERROR_SECRET_0xABCDEF/clip.mp4"),
                "nothing from where the file is, whatever its name looks like");
    }
}
