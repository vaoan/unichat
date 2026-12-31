package app.unichat.cloud;

import app.unichat.support.I18n;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpTest {
    private static final HttpClient CLIENT = HttpClient.newHttpClient();

    @Test
    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "a fake on 127.0.0.1, inside the test")
    void aServerThatNeverAnswersInTimeSaysSo() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + silent.getLocalPort() + "/"))
                    .timeout(Duration.ofNanos(1)).build();
            IOException e = assertThrows(IOException.class, () -> Http.send(CLIENT, request, HttpResponse.BodyHandlers.discarding()));
            assertEquals(I18n.t("cloud.error.noAnswer"), e.getMessage());
        }
    }

    /** Every request has a deadline: a question its own, a file the time its size takes at the slowest, never none. */
    @Test
    void everyRequestWaitsForItsAnswerOnlySoLong() {
        URI at = URI.create("http://127.0.0.1:1/dav/a.jpg");
        assertEquals(Duration.ofSeconds(5), Http.bounded(HttpRequest.newBuilder(at).timeout(Duration.ofSeconds(5)).build()).timeout().orElseThrow(),
                "a question keeps its own");
        assertEquals(WebDav.ANSWER, Http.bounded(HttpRequest.newBuilder(at).GET().build()).timeout().orElseThrow(), "a file coming down: its answer");
        HttpRequest put = HttpRequest.newBuilder(at).header("Authorization", "Basic x")
                .PUT(HttpRequest.BodyPublishers.ofByteArray(new byte[(int) Http.SLOWEST_BYTES_PER_SECOND * 60])).build();
        HttpRequest bounded = Http.bounded(put);
        assertEquals(WebDav.ANSWER.plusSeconds(60), bounded.timeout().orElseThrow(), "a minute's worth at the slowest");
        assertEquals("PUT", bounded.method());
        assertEquals(put.headers(), bounded.headers());
        assertEquals(60 * Http.SLOWEST_BYTES_PER_SECOND, bounded.bodyPublisher().orElseThrow().contentLength());
        HttpRequest streamed = HttpRequest.newBuilder(at).PUT(HttpRequest.BodyPublishers.ofInputStream(java.io.InputStream::nullInputStream)).build();
        assertEquals(WebDav.ANSWER.plus(Http.UNKNOWN_SIZE), Http.bounded(streamed).timeout().orElseThrow(), "a size not known: long, never forever");
    }

    @Test
    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "a fake on 127.0.0.1, inside the test")
    void anInterruptedWaitFailsAndKeepsTheInterrupt() throws Exception {
        try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + silent.getLocalPort() + "/")).build();
            Thread.currentThread().interrupt();
            try {
                IOException e = assertThrows(IOException.class, () -> Http.send(CLIENT, request, HttpResponse.BodyHandlers.discarding()));
                assertInstanceOf(InterruptedException.class, e.getCause());
                assertTrue(Thread.currentThread().isInterrupted(), "the interrupt is kept for whoever runs this thread");
            } finally {
                Thread.interrupted();
            }
        }
    }
}
