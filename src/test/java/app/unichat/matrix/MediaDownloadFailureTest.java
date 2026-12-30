package app.unichat.matrix;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Two WhatsApp GIFs never came on the person's Windows PC with nothing in the log to say why. WhatsApp's bridge fetches its
 * direct media from WhatsApp when it's asked for, and asks the phone again for one WhatsApp no longer has: what it
 * answered is logged now, never the address, which came in a stranger's message.
 */
class MediaDownloadFailureTest {
    private static final String WHATSAPP_GIF = "mxc://media-whatsapp.localhost/8J-QiP4TADc0ODY2NDgwOTQzMTY2QGxpZA";

    @Test
    void aWhatsappGifTheBridgeCantFetchSaysWhatTheBridgeAnswered() {
        assertEquals("Media not downloaded (whatsapp's direct media): 404 COM.BEEPER.MEDIA_RELOAD_NEEDED",
                MediaDownloader.failure(WHATSAPP_GIF, new CompletionException(new MatrixException(404, "COM.BEEPER.MEDIA_RELOAD_NEEDED",
                        "Media is no longer available on WhatsApp servers and must be re-requested from your phone"))));
        assertEquals("Media not downloaded (whatsapp's direct media): 504 M_NOT_FOUND",
                MediaDownloader.failure(WHATSAPP_GIF, new MatrixException(504, "M_NOT_FOUND", "Phone did not respond in time")));
    }

    @Test
    void otherPlacesAndOtherFailuresAreNamedByKindOnly() {
        assertEquals("Media not downloaded (the server): 404 M_NOT_FOUND",
                MediaDownloader.failure("mxc://unichat.localhost/abc", new MatrixException(404, "M_NOT_FOUND", "Not found")));
        assertEquals("Media not downloaded (a web address): IOException",
                MediaDownloader.failure("https://example.com/secret-name.gif", new java.io.IOException("https://example.com/secret-name.gif")));
        assertEquals("Media not downloaded (the server): MatrixException",
                MediaDownloader.failure("mxc://unichat.localhost/abc", new MatrixException(0, null, "No URL")));
    }
}
