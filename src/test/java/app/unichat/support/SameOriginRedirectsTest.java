package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The JDK's {@code Redirect.NORMAL} drops {@code Authorization} and {@code Cookie} on a redirect to another origin, but
 * goes on: a 307 or 308 sends the same PUT, the person's file in it, to whatever host the answer names, and a 2xx there
 * reads as saved (2026-12-27, proven with two servers here). A request that is signed or carries a body is followed by
 * hand, and only within its origin; a plain GET may go elsewhere, without what signed it.
 */
class SameOriginRedirectsTest {
    private static final String SIGNED = "Bearer " + "not-" + "a-real-one";

    private static HttpRequest.Builder signed(URI to) {
        return HttpRequest.newBuilder(to).header("Authorization", SIGNED).header("Cookie", "session=" + "kept");
    }

    private static HttpResponse<String> send(HttpRequest r) throws java.io.IOException, InterruptedException {
        return SameOriginRedirects.send(HttpClients.Kind.SIGNED.client(), r, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void thePlainJdkClientSendsTheBodyToAnotherOriginThatsWhyThisExists() throws Exception {
        try (RedirectingServer first = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
            first.to(307, other.uri("/elsewhere").toString());
            HttpResponse<Void> r = HttpClients.Kind.WEB.client().send(signed(first.uri("/file"))
                    .PUT(HttpRequest.BodyPublishers.ofString("the file")).build(), HttpResponse.BodyHandlers.discarding());
            assertEquals(200, r.statusCode());
            assertEquals("the file", other.arrived().getFirst().body(), "the JDK followed with the body");
            assertEquals("null", other.arrived().getFirst().authorization(), "the JDK dropped the token itself");
        }
    }

    @Test
    void aSignedPutRedirectedToAnotherOriginIsNeverSentThere() throws Exception {
        for (int code : new int[] {301, 302, 307, 308}) {
            try (RedirectingServer first = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
                first.to(code, other.uri("/elsewhere").toString());
                HttpResponse<String> r = send(signed(first.uri("/file")).PUT(HttpRequest.BodyPublishers.ofString("the file")).build());
                assertEquals(code, r.statusCode(), "the redirect is the answer: the caller sees it isn't saved");
                assertEquals(List.of(), other.arrived(), "nothing reached the other origin on a " + code);
            }
        }
    }

    @Test
    void aSignedGetGoesToAnotherOriginWithoutWhatSignedIt() throws Exception {
        try (RedirectingServer first = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
            first.to(302, other.uri("/media").toString());
            other.answers(200, "{\"there\":true}");
            HttpResponse<String> r = send(signed(first.uri("/download")).GET().build());
            assertEquals(200, r.statusCode());
            assertEquals("{\"there\":true}", r.body());
            RedirectingServer.Arrived got = other.arrived().getFirst();
            assertEquals("GET", got.method());
            assertEquals("null", got.authorization());
            assertEquals("null", got.cookie());
        }
    }

    @Test
    void withinItsOriginARedirectKeepsTheMethodTheBodyAndTheCredentials() throws Exception {
        try (RedirectingServer first = new RedirectingServer()) {
            first.to(307, first.uri("/moved").toString());
            HttpResponse<String> r = send(signed(first.uri("/file")).PUT(HttpRequest.BodyPublishers.ofString("the file")).build());
            assertEquals(200, r.statusCode());
            RedirectingServer.Arrived landed = first.arrived().get(1);
            assertEquals(new RedirectingServer.Arrived("PUT", "/moved", SIGNED, "session=kept", "the file"), landed);
        }
    }

    /**
     * A write answered 303 (or a POST 301/302) became a GET of another page, whose 200 read as the write's own: a backup
     * "saved" that wrote nothing (security review). A write follows only a 307 or 308 within its origin; any other
     * redirect is its answer, a failure to every caller.
     */
    @Test
    void aWriteIsNeverJudgedByAnotherPagesAnswer() throws Exception {
        for (int code : new int[] {301, 302, 303}) {
            for (String method : new String[] {"PUT", "POST"}) {
                try (RedirectingServer first = new RedirectingServer()) {
                    first.to(code, first.uri("/ok").toString());
                    HttpResponse<String> r = send(signed(first.uri("/file")).method(method, HttpRequest.BodyPublishers.ofString("x")).build());
                    assertEquals(code, r.statusCode(), method + " " + code);
                    assertEquals(1, first.arrived().size(), "/ok never asked: " + method + " " + code);
                }
            }
        }
    }

    /** What else a request carries (Dropbox's path in its header) never goes to another origin: only what any page may see. */
    @Test
    void aGetToAnotherOriginTakesOnlyHarmlessHeaders() {
        HttpRequest r = HttpRequest.newBuilder(URI.create("https://content.example.org/a")).header("Dropbox-API-Arg", "{\"path\":\"/Unichat/vault\"}")
                .header("Accept", "application/json").GET().build();
        HttpRequest next = app.unichat.Present.of(SameOriginRedirects.next(r, 302, Optional.of("https://cdn.example.net/x")));
        assertEquals(Optional.empty(), next.headers().firstValue("Dropbox-API-Arg"));
        assertEquals(Optional.of("application/json"), next.headers().firstValue("Accept"));
        HttpRequest same = app.unichat.Present.of(SameOriginRedirects.next(r, 302, Optional.of("/b")));
        assertTrue(same.headers().firstValue("Dropbox-API-Arg").isPresent(), "within its origin it keeps them");
    }

    @Test
    void redirectsThatNeverEndStopAfterFive() throws Exception {
        try (RedirectingServer a = new RedirectingServer(); RedirectingServer b = new RedirectingServer()) {
            a.to(302, b.uri("/b").toString());
            b.to(302, a.uri("/a").toString());
            HttpResponse<String> r = send(HttpRequest.newBuilder(a.uri("/start")).GET().build());
            assertEquals(302, r.statusCode());
            assertEquals(6, a.arrived().size() + b.arrived().size(), "the first ask and five hops");
        }
    }

    @Test
    void neverFromHttpsToPlainHttpNorToAnotherScheme() {
        HttpRequest get = HttpRequest.newBuilder(URI.create("https://example.org/a")).GET().build();
        assertNull(SameOriginRedirects.next(get, 302, Optional.of("http://example.org/b")));
        assertNull(SameOriginRedirects.next(get, 302, Optional.of("file:///etc/passwd")));
        assertNull(SameOriginRedirects.next(get, 302, Optional.empty()), "a redirect that names nowhere");
        assertNull(SameOriginRedirects.next(get, 302, Optional.of("https://exa\u212Aple.org/b")), "a host with a letter that only looks like one");
        assertNull(SameOriginRedirects.next(get, 200, Optional.of("https://example.org/b")), "not a redirect");
        HttpRequest up = SameOriginRedirects.next(HttpRequest.newBuilder(URI.create("http://example.org/a")).GET().build(), 302,
                Optional.of("https://example.org/b"));
        assertEquals(URI.create("https://example.org/b"), up == null ? null : up.uri());
    }

    @Test
    void theSameOriginIsTheSameSchemeHostAndPort() {
        HttpRequest put = HttpRequest.newBuilder(URI.create("https://Example.org/a")).header("Authorization", SIGNED)
                .PUT(HttpRequest.BodyPublishers.ofString("x")).build();
        HttpRequest same = SameOriginRedirects.next(put, 307, Optional.of("https://example.org:443/b"));
        assertTrue(same != null && same.headers().firstValue("Authorization").isPresent(), "the default port and the host's case are the same origin");
        assertNull(SameOriginRedirects.next(put, 307, Optional.of("https://example.org:8443/b")), "another port");
        assertNull(SameOriginRedirects.next(put, 307, Optional.of("https://cdn.example.org/b")), "another host");
        assertNull(SameOriginRedirects.next(put, 307, Optional.of("http://example.org/b")), "another scheme");
    }
}
