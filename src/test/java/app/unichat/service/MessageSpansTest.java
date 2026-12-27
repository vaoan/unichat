package app.unichat.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static app.unichat.service.MessageSpans.Kind.BOLD;
import static app.unichat.service.MessageSpans.Kind.CODE;
import static app.unichat.service.MessageSpans.Kind.ITALIC;
import static app.unichat.service.MessageSpans.Kind.LINK;
import static app.unichat.service.MessageSpans.Kind.TEXT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageSpansTest {
    @Test
    void tokenizesLinksAndMarkdown() {
        List<MessageSpans.Span> spans = MessageSpans.tokenize("Escribe **login** en `bot`, ver https://ejemplo.com/a?b=1. _ya_");
        assertEquals(List.of(
                new MessageSpans.Span(TEXT, "Escribe "),
                new MessageSpans.Span(BOLD, "login"),
                new MessageSpans.Span(TEXT, " en "),
                new MessageSpans.Span(CODE, "bot"),
                new MessageSpans.Span(TEXT, ", ver "),
                new MessageSpans.Span(LINK, "https://ejemplo.com/a?b=1"),
                new MessageSpans.Span(TEXT, ". "),
                new MessageSpans.Span(ITALIC, "ya")), spans);
    }

    @Test
    void doesNotTreatSnakeCaseOrMathAsItalic() {
        assertEquals(List.of(new MessageSpans.Span(TEXT, "user_name_here 2*3*4")), MessageSpans.tokenize("user_name_here 2*3*4"));
    }

    @Test
    void jumboEmoji() {
        assertTrue(MessageSpans.isJumboEmoji("😂"));
        assertTrue(MessageSpans.isJumboEmoji("❤️ 👍"));
        assertTrue(MessageSpans.isJumboEmoji("👍🏽"));
        assertFalse(MessageSpans.isJumboEmoji("ok 👍"));
        assertFalse(MessageSpans.isJumboEmoji("😂😂😂😂"));
    }

    @Test
    void aLongAddressIsWhole() {
        String url = "https://a.example/" + "x".repeat(100);
        assertEquals(List.of(url), app.unichat.support.Urls.in("mira " + url + "."));
    }

    @Test
    void aBareWwwAddressIsALinkToItsHttpsPage() {
        assertEquals(List.of(new MessageSpans.Span(TEXT, "ve a "), new MessageSpans.Span(LINK, "www.example.com/x"), new MessageSpans.Span(TEXT, ".")),
                MessageSpans.tokenize("ve a www.example.com/x."), "shown as written");
        assertEquals(List.of("https://www.example.com/x"), app.unichat.support.Urls.in("ve a www.example.com/x."), "and it leads to https");
    }
}
