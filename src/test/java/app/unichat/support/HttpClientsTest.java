package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The core kept ten HTTP clients alive (2026-12-26: ten selector threads, each client with its pool and buffers), one a
 * class or even one a call, most with the same settings. Five kinds, shared, each apart only for settings that differ.
 */
class HttpClientsTest {
    /** Not Unichat's to share yet: the update check is another part's, and moves to {@code WEB} with it. */
    private static final Set<String> NOT_YET = Set.of("update/UpdateChecker.java");
    private static final Pattern OWN_CLIENT = Pattern.compile("HttpClient\\.new(Builder|HttpClient)\\(");

    @Test
    void thereAreFiveKindsEachOneClientHoweverOftenAsked() {
        assertEquals(List.of("LOCAL", "MATRIX", "WEB", "SIGNED", "LINKS"),
                Stream.of(HttpClients.Kind.values()).map(Enum::name).toList());
        for (HttpClients.Kind k : HttpClients.Kind.values()) {
            HttpClient first = k.client(); // NOPMD: CloseResource, the shared one
            int built = HttpClients.built();
            assertSame(first, k.client(), k.name());
            assertSame(first, HttpClients.of(k), k.name());
            assertEquals(built, HttpClients.built(), "asked again, nothing built: " + k);
        }
    }

    @Test
    void eachKindKeepsTheSettingsItIsApartFor() {
        assertSettings(HttpClients.Kind.LOCAL, HttpClient.Redirect.NEVER, Optional.empty(), HttpClient.Version.HTTP_1_1);
        assertSettings(HttpClients.Kind.MATRIX, HttpClient.Redirect.NORMAL, Optional.empty(), HttpClient.Version.HTTP_2);
        assertSettings(HttpClients.Kind.WEB, HttpClient.Redirect.NORMAL, Optional.of(Duration.ofSeconds(20)), HttpClient.Version.HTTP_2);
        // A token or a cookie never follows a redirect, and a link's hops are each checked by the inspector itself.
        assertSettings(HttpClients.Kind.SIGNED, HttpClient.Redirect.NEVER, Optional.of(Duration.ofSeconds(20)), HttpClient.Version.HTTP_2);
        assertSettings(HttpClients.Kind.LINKS, HttpClient.Redirect.NEVER, Optional.of(Duration.ofSeconds(10)), HttpClient.Version.HTTP_2);
        assertNotSame(HttpClients.Kind.LINKS.client(), HttpClients.Kind.SIGNED.client(), "the links' pool holds only what the inspector opened");
    }

    @Test
    void aClientThatEndedIsBuiltAgainForTheNextAsk() throws InterruptedException {
        // No part keeps one (lessons.tsv shared-http-client-kept): each asks at its send, so the next send gets a working one.
        HttpClient shared = HttpClients.Kind.WEB.client(); // NOPMD: CloseResource, ended below on purpose
        shared.shutdownNow();
        assertTrue(shared.awaitTermination(Duration.ofMinutes(1)));
        HttpClient next = HttpClients.Kind.WEB.client(); // NOPMD: CloseResource, the shared one
        assertNotSame(shared, next);
        assertFalse(next.isTerminated());
    }

    @Test
    void aClientOfItsOwnIsNeverTheSharedOne() {
        try (HttpClient own = HttpClients.Kind.LOCAL.fresh()) {
            assertNotSame(HttpClients.Kind.LOCAL.client(), own);
            assertEquals(HttpClients.Kind.LOCAL.client().version(), own.version(), "the same settings");
        }
    }

    @Test
    void noPartBuildsAClientOfItsOwn() throws IOException {
        Path root = Path.of("src/main/java/app/unichat");
        try (Stream<Path> files = Files.walk(root)) {
            List<String> own = files.filter(f -> f.toString().endsWith(".java"))
                    .filter(f -> !f.endsWith("support/HttpClients.java"))
                    .filter(f -> !NOT_YET.contains(root.relativize(f).toString().replace('\\', '/')))
                    .filter(HttpClientsTest::buildsOne)
                    .map(Path::toString).toList();
            assertEquals(List.of(), own, "a client of its own: use HttpClients.Kind");
        }
    }

    private static boolean buildsOne(Path f) {
        try {
            return OWN_CLIENT.matcher(Files.readString(f, StandardCharsets.UTF_8)).find();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void assertSettings(HttpClients.Kind k, HttpClient.Redirect redirect, Optional<Duration> connect,
                                       HttpClient.Version version) {
        HttpClient c = k.client(); // NOPMD: CloseResource, the shared one
        assertEquals(redirect, c.followRedirects(), k.name());
        assertEquals(connect, c.connectTimeout(), k.name());
        assertEquals(version, c.version(), k.name());
    }
}
