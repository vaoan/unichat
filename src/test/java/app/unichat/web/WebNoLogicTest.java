package app.unichat.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The web window is only a window: every text it shows is the core's, it reaches the core only through the contract,
 * it never puts markup together from text, and it never keeps the token.
 */
class WebNoLogicTest {
    static final Path WEB = Path.of("src/main/resources/app/unichat/wire/web");
    private static final Pattern WORDS = Pattern.compile("[A-Za-z]{2,}\\s+[A-Za-z]{2,}");
    private static final Pattern NOT_ASCII_LETTER = Pattern.compile("[\\p{L}&&[^\\p{ASCII}]]");
    private static final Pattern TAG = Pattern.compile("<[^>]*>");
    private static final Pattern NAMED_ATTRIBUTE = Pattern.compile("\\b(aria-label|title|placeholder|alt)=\"[^\"$]*[A-Za-z]");

    /** The window's own scripts: neither the vendored modules nor the generated contract. */
    static List<Path> scripts() throws IOException {
        try (Stream<Path> all = Files.walk(WEB)) {
            return all.filter(p -> p.toString().endsWith(".js") && !p.startsWith(WEB.resolve("vendor"))
                    && !p.equals(WEB.resolve("contract.js"))).sorted().toList();
        }
    }

    private static String read(Path p) throws IOException { return Files.readString(p, StandardCharsets.UTF_8); }

    @Test
    void theWebWindowHoldsNoTextOfItsOwn() throws Exception {
        List<String> found = new ArrayList<>();
        for (Path p : scripts()) {
            JsText js = JsText.of(read(p));
            for (String s : js.strings()) {
                if (WORDS.matcher(s).find() || NOT_ASCII_LETTER.matcher(s).find()) found.add(p.getFileName() + ": '" + s + "'");
            }
            for (String markup : js.markup()) {
                Matcher named = NAMED_ATTRIBUTE.matcher(markup);
                if (named.find()) found.add(p.getFileName() + ": " + named.group());
                String text = TAG.matcher(markup).replaceAll(" ");
                if (text.chars().anyMatch(Character::isLetter)) found.add(p.getFileName() + ": text in markup: " + text.strip());
            }
        }
        assertEquals(List.of(), found, "every text a window shows comes from the core (texts_text, a role's answer)");
    }

    @Test
    void theWebWindowCallsOnlyTheContract() throws Exception {
        for (Path p : scripts()) {
            String code = JsText.of(read(p)).code();
            if (!p.endsWith("client.js")) assertFalse(code.contains("fetch("), p + " reaches the core itself");
            assertFalse(code.contains("innerHTML") || code.contains("dangerouslySetInnerHTML"), p + " builds markup from text");
        }
    }

    @Test
    void theTokenIsNeverStored() throws Exception {
        Pattern stored = Pattern.compile("sessionStorage\\.\\w+\\(([^,)]*)");
        for (Path p : scripts()) {
            String code = JsText.of(read(p)).code();
            assertFalse(code.contains("localStorage"), p + " keeps something for good");
            boolean client = p.endsWith("client.js");
            if (!client) assertFalse(code.contains("sessionStorage"), p + " keeps something in the tab");
            Matcher m = stored.matcher(code);
            while (m.find()) {
                String key = m.group(1).strip();
                // The tab's window id (no secret) and the code for a reload (once, rotated): never the token.
                assertFalse(!key.equals("WINDOW_KEY") && !key.equals("AGAIN_KEY"), p + " keeps " + key);
            }
        }
    }
}
