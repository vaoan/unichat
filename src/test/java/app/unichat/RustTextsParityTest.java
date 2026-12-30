package app.unichat;

import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.wire.Contract;
import app.unichat.wire.ContractCheck;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireServer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@code texts.text}, which the Rust core answers itself: for every key of both bundles, a key no bundle has and keys a
 * stranger could send, in both languages, its answer is the Java core's byte for byte, as the contract says, and the
 * call never reached the Java core (its tally). Runs with {@code -Dunichat.rustCore=<binary>}.
 */
class RustTextsParityTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    /** Every key of {@code messages<suffix>.properties}. */
    private static java.util.Set<String> keysOf(String suffix) throws IOException {
        Properties p = new Properties();
        try (InputStream in = Objects.requireNonNull(I18n.class.getResourceAsStream("/app/unichat/i18n/messages" + suffix + ".properties"));
             InputStreamReader text = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            p.load(text);
        }
        return p.stringPropertyNames();
    }

    /** The answer's bytes and content type for {@code texts.text(key)} asked of the core at {@code at}. */
    private static List<Object> ask(URI at, String token, String key) throws IOException, InterruptedException {
        byte[] call = JSON.writeValueAsBytes(JSON.createObjectNode().put("role", "texts").put("method", "text")
                .set("args", JSON.createArrayNode().add(key)));
        HttpRequest req = HttpRequest.newBuilder(at.resolve("/rpc")).header("Authorization", "Bearer " + token)
                .header(WireServer.CONTRACT, Contract.CURRENT.toString()).header("X-Unichat-Window", "parity")
                .POST(HttpRequest.BodyPublishers.ofByteArray(call)).build();
        HttpResponse<byte[]> r = HTTP.send(req, HttpResponse.BodyHandlers.ofByteArray());
        return List.of(r.statusCode(), r.headers().firstValue("Content-Type").orElse(""), r.body());
    }

    @Test
    void everyTextIsTheJavaCoresByteForByteAndNeverAskedOfIt() throws Exception {
        String binary = Objects.requireNonNullElse(RustCore.binary(), "");
        assumeTrue(!binary.isEmpty(), "-Dunichat.rustCore names no binary");
        java.util.SortedSet<String> keys = new TreeSet<>(keysOf(""));
        keys.addAll(keysOf("_es"));
        keys.addAll(List.of("no.such.key", "", "quote \" back \\ slash", "control \u0001\u001f\t\n", "ñ 😀 </script>"));
        JsonNode contract;
        try (InputStream in = Objects.requireNonNull(Contract.class.getResourceAsStream("/app/unichat/wire/contract.json"))) {
            contract = JSON.readTree(in);
        }
        JsonNode result = contract.path("roles").path("texts").path("text").path(0).path("result");
        Locale was = I18n.locale();
        MockChatService svc = new MockChatService();
        List<String> told;
        int asked = 0;
        try (WireServer server = WireServer.start(CoreRoles.full(svc))) {
            RustCore rust = RustCore.start(binary, server.address());
            try (rust) {
                for (String language : List.of("es", "en")) {
                    I18n.use(language);
                    for (String key : keys) {
                        List<Object> java = ask(server.address(), server.token(), key);
                        List<Object> mine = ask(rust.address(), server.token(), key);
                        asked++;
                        assertEquals(java.subList(0, 2), mine.subList(0, 2), language + " " + key);
                        assertArrayEquals((byte[]) java.get(2), (byte[]) mine.get(2), language + " " + key);
                        JsonNode value = JSON.readTree((byte[]) mine.get(2)).path("value");
                        assertEquals(I18n.t(key), value.asText(), key);
                        assertEquals(List.of(), ContractCheck.problems(value, result, contract.path("$defs")), key);
                    }
                }
            } finally {
                I18n.use(was.toLanguageTag());
                svc.stop();
            }
            told = rust.told();
        }
        assertTrue(told.contains("ported texts.text"), String.valueOf(told));
        assertTrue(told.contains("answered texts.text " + asked), String.valueOf(told));
        List<String> forwarded = new ArrayList<>();
        for (String l : told) if (l.startsWith("forwarded texts.text")) forwarded.add(l);
        assertEquals(List.of(), forwarded, "texts.text never reached the Java core");
        assertTrue(told.stream().noneMatch(l -> l.startsWith("unread ") || l.startsWith("deferred ")), "every call read and answered: " + told);
    }
}
