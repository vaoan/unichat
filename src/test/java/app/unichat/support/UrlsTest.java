package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UrlsTest {
    @Test
    void aSpaceIsNeverAPlus() {
        assertEquals("con%20espacio", Urls.enc("con espacio"));
    }

    @Test
    void aPlusStaysAPlusOnceDecoded() {
        assertEquals("%2B57%20300", Urls.enc("+57 300"));
        assertEquals("/+57 300", URI.create("http://h/" + Urls.enc("+57 300")).getPath());
    }

    @Test
    void matrixIdsAndNonAsciiAreEscaped() {
        assertEquals("%21room%3Aexample.org", Urls.enc("!room:example.org"));
        assertEquals("a%2Fb%3Fc%23d", Urls.enc("a/b?c#d"));
        assertEquals("ni%C3%B1o", Urls.enc("niño"));
    }

    @Test
    void addressesInTextWithoutTheSentencesPunctuation() {
        assertEquals(java.util.List.of("https://youtu.be/abc", "http://x.org/a?b=1"),
                Urls.in("mira https://youtu.be/abc, y http://x.org/a?b=1."));
        assertEquals(java.util.List.of(), Urls.in(null));
    }

    /** A Markdown link ("[address](address?query)") is two addresses: it was one of both, given to yt-dlp as it was. */
    @Test
    void aMarkdownLinkIsTwoAddressesNotOneOfBoth() {
        assertEquals(java.util.List.of("https://www.instagram.com/reel/X1/", "https://www.instagram.com/reel/X1/?igsh=a"),
                Urls.in("[https://www.instagram.com/reel/X1/](https://www.instagram.com/reel/X1/?igsh=a)"));
        org.junit.jupiter.api.Assertions.assertTrue(Urls.samePage("https://www.instagram.com/reel/X1/", "https://www.instagram.com/reel/X1?igsh=a"));
        org.junit.jupiter.api.Assertions.assertFalse(Urls.samePage("https://www.instagram.com/reel/X1/", "https://www.instagram.com/reel/X2/"));
    }

    /** A bare "www." address is a web address too, to the https:// page: the same check opens it as any other. */
    @Test
    void aBareWwwAddressIsFoundAsItsHttpsPage() {
        assertEquals(java.util.List.of("https://www.example.com/a?b=1", "https://WWW.Ejemplo.co"),
                Urls.in("mira www.example.com/a?b=1, y (WWW.Ejemplo.co)."));
        assertEquals(java.util.List.of("https://www.example.com/"), Urls.in("https://www.example.com/"), "never twice");
        assertEquals(java.util.List.of(), Urls.in("ana@www.example.com, www., www.sinpunto, xwww.example.com, a/www.example.com"),
                "an email, nothing after it, no domain, inside a word or a path: none");
        assertEquals("https://www.example.com", Urls.href("www.example.com"));
        assertEquals("http://x.org", Urls.href("http://x.org"));
    }
}
