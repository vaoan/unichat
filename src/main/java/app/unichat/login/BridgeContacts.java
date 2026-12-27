package app.unichat.login;

import app.unichat.api.BridgeSignIn;

import app.unichat.model.Contact;
import app.unichat.support.HttpClients;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

import static app.unichat.support.Urls.enc;

/**
 * A bridge's contacts API (bridgev2 provisioning {@code /v3/contacts|search_users|resolve_identifier|create_dm}) for
 * one login. Bridges that don't implement listing or search answer 404 {@code M_UNRECOGNIZED}: that's "not
 * available here" (empty Optional), not an error. Only the user's typed query is sent.
 */
public final class BridgeContacts {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClients.Kind.LOCAL.client();
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final LoginApi api;

    /** @param base e.g. {@code http://127.0.0.1:29318/_matrix/provision} */
    public BridgeContacts(String base, String accessToken, String userId, @Nullable String loginId) {
        this.api = new LoginApi(base, accessToken, userId, loginId);
    }

    public Optional<List<Contact>> list() throws IOException, InterruptedException {
        JsonNode j = call("GET", "/v3/contacts", null);
        return j == null ? Optional.empty() : Optional.of(contacts(j.path("contacts")));
    }

    public Optional<List<Contact>> search(String query) throws IOException, InterruptedException {
        JsonNode j = call("POST", "/v3/search_users", JSON.createObjectNode().put("query", query));
        return j == null ? Optional.empty() : Optional.of(contacts(j.path("results")));
    }

    /** A phone number, @username… as the network knows it; null when nobody matches. */
    public @Nullable Contact resolve(String identifier) throws IOException, InterruptedException {
        try {
            JsonNode j = call("GET", "/v3/resolve_identifier/" + enc(identifier), null);
            return j == null || j.path("id").asText("").isEmpty() ? null : contact(j);
        } catch (BridgeSignIn.BridgeLoginException e) {
            if ("M_NOT_FOUND".equals(e.errcode())) return null;
            throw e;
        }
    }

    /** Opens (creating if needed) the DM with {@code contactId}; returns its room id. */
    public String createDm(String contactId) throws IOException, InterruptedException {
        JsonNode j = call("POST", "/v3/create_dm/" + enc(contactId), JSON.createObjectNode());
        if (j == null) throw new BridgeSignIn.BridgeLoginException("M_UNRECOGNIZED", I18n.t("login.contacts.unsupported"));
        String room = j.path("dm_room_mxid").asText("");
        if (room.isEmpty()) throw new BridgeSignIn.BridgeLoginException("M_UNKNOWN", I18n.t("login.contacts.noChat"));
        return room;
    }

    static List<Contact> contacts(JsonNode arr) {
        List<Contact> out = new ArrayList<>();
        for (JsonNode n : arr) out.add(contact(n));
        return out;
    }

    private static Contact contact(JsonNode n) {
        List<String> ids = new ArrayList<>();
        for (JsonNode i : n.path("identifiers")) ids.add(i.asText());
        return new Contact(n.path("id").asText(), n.path("name").asText(""), ids, blank(n.path("mxid").asText("")),
                blank(n.path("dm_room_mxid").asText("")));
    }

    private static @Nullable String blank(String s) {
        return s.isEmpty() ? null : s;
    }

    /** The response, or null when the bridge doesn't have this endpoint. */
    private @Nullable JsonNode call(String method, String path, @Nullable JsonNode body) throws IOException, InterruptedException {
        return api.call(HTTP, method, path, "", body, TIMEOUT);
    }
}
