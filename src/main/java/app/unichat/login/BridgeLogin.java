package app.unichat.login;

import app.unichat.api.BridgeSignIn;
import app.unichat.support.HttpClients;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

import static app.unichat.support.Urls.enc;

/**
 * A bridge's own login API (mautrix bridgev2 provisioning, {@code /_matrix/provision/v3/login/...}): the bridge says
 * which login methods it has and what each step needs, so Unichat never hardcodes them. Authenticated with the
 * user's Matrix access token. Blocking calls: use off the FX thread.
 */
public final class BridgeLogin implements BridgeSignIn {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String base;
    private final String accessToken;
    private final String userId;

    /** @param base e.g. {@code http://127.0.0.1:29318/_matrix/provision} */
    public BridgeLogin(String base, String accessToken, String userId) {
        this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        this.accessToken = accessToken;
        this.userId = userId;
    }


    /** The accounts signed in on this bridge (whoami): the source of truth, no bot chat needed. */
    @Override
    public List<Account> accounts() throws IOException, InterruptedException {
        List<Account> out = new ArrayList<>();
        for (JsonNode l : call("GET", "/v3/whoami", null, Duration.ofSeconds(30)).path("logins")) {
            JsonNode st = l.path("state");
            String state = text(st, "state_event");
            String name = text(l, "name");
            if (name == null) name = text(l.path("profile"), "name");
            out.add(new Account(l.path("id").asText(), name, state));
        }
        return out;
    }

    @Override
    public List<Flow> flows() throws IOException, InterruptedException {
        List<Flow> out = new ArrayList<>();
        for (JsonNode f : call("GET", "/v3/login/flows", null, Duration.ofSeconds(30)).path("flows")) {
            out.add(new Flow(f.path("id").asText(), f.path("name").asText(), f.path("description").asText()));
        }
        return out;
    }

    @Override
    public Step start(String flowId) throws IOException, InterruptedException {
        return step(call("POST", "/v3/login/start/" + enc(flowId), JSON.createObjectNode(), Duration.ofSeconds(60)));
    }

    /** Sends a user_input or cookies step: values keyed by field id. */
    @Override
    public Step submit(Step step, Map<String, String> values) throws IOException, InterruptedException {
        ObjectNode body = JSON.createObjectNode();
        values.forEach(body::put);
        return step(call("POST", "/v3/login/step/" + enc(step.loginId()) + "/" + enc(step.stepId()) + "/" + enc(step.type()),
                body, Duration.ofMinutes(2)));
    }

    /** For display_and_wait: returns when the user did the thing (scanned the QR…) or the step changed (new QR). */
    @Override
    public Step await(Step step) throws IOException, InterruptedException {
        return step(call("POST", "/v3/login/step/" + enc(step.loginId()) + "/" + enc(step.stepId()) + "/display_and_wait",
                JSON.createObjectNode(), Duration.ofMinutes(10)));
    }

    @Override
    public void cancel(Step step) {
        try {
            call("POST", "/v3/login/cancel/" + enc(step.loginId()), JSON.createObjectNode(), Duration.ofSeconds(10));
        } catch (IOException e) {
            // Already gone.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Another device's QR login token accepted with this bridge's login {@code loginId}, as a phone scanning it would:
     * Telegram's bridge as Unichat patches it ({@code native/patches/telegram}), the token in the body only. A refusal is
     * the bridge's {@link BridgeLoginException} (Telegram's by name: {@code FI.MAU.TELEGRAM.TOKEN_EXPIRED}…; a bridge
     * without the patch answers {@code M_UNRECOGNIZED}).
     */
    public Accepted acceptLoginToken(String loginId, String url) throws IOException, InterruptedException {
        ObjectNode body = JSON.createObjectNode().put("url", url);
        JsonNode said = Provisioning.call(HttpClients.Kind.LOCAL.client(), "POST", base + "/v3/telegram/accept_login_token?login_id=" + enc(loginId)
                + "&user_id=" + enc(userId), accessToken, body, Duration.ofSeconds(30)).orThrow();
        return new Accepted(said.path("country").asText(""), said.path("password_pending").asBoolean(false));
    }

    /**
     * What Telegram says of a device let in ({@link #acceptLoginToken}): where it connects from, as Telegram places it ("" when
     * it doesn't say; never the device's own words, which its holder writes), and whether its two-step password is still asked.
     */
    public record Accepted(String country, boolean passwordPending) {}

    /** The bridge's login {@code loginId} signed out (bridgev2's own logout: the login and its session end). */
    public void logout(String loginId) throws IOException, InterruptedException {
        var _ = call("POST", "/v3/logout/" + enc(loginId), JSON.createObjectNode(), Duration.ofSeconds(30));
    }

    // ---------------------------------------------------------------- parsing

    static Step step(JsonNode j) {
        String type = j.path("type").asText();
        List<Field> fields = new ArrayList<>();
        for (JsonNode f : j.path("user_input").path("fields")) {
            List<String> options = new ArrayList<>();
            for (JsonNode o : f.path("options")) options.add(o.asText());
            fields.add(new Field(f.path("type").asText(), f.path("id").asText(), f.path("name").asText(),
                    f.path("description").asText(), text(f, "default_value"), f.path("optional").asBoolean(false),
                    text(f, "pattern"), List.copyOf(options)));
        }
        Display display = null;
        JsonNode d = j.path("display_and_wait");
        if (!d.isMissingNode()) {
            display = new Display(d.path("type").asText(), text(d, "data"), text(d, "image_url"), d.path("can_cancel").asBoolean(false));
        }
        CookieParams cookies = null;
        JsonNode c = j.path("cookies");
        if (!c.isMissingNode()) {
            List<CookieField> cf = new ArrayList<>();
            for (JsonNode f : c.path("fields")) {
                List<Source> sources = new ArrayList<>();
                for (JsonNode s : f.path("sources")) {
                    sources.add(new Source(s.path("type").asText(), s.path("name").asText(), text(s, "cookie_domain")));
                }
                cf.add(new CookieField(f.path("id").asText(), f.path("required").asBoolean(false), List.copyOf(sources), text(f, "pattern")));
            }
            cookies = new CookieParams(c.path("url").asText(), text(c, "user_agent"), List.copyOf(cf), text(c, "extract_js"),
                    text(c, "wait_for_url_pattern"));
        }
        return new Step(j.path("login_id").asText(), type, j.path("step_id").asText(), j.path("instructions").asText(""),
                List.copyOf(fields), display, cookies, text(j.path("complete"), "user_login_id"));
    }

    private static @Nullable String text(JsonNode n, String key) {
        JsonNode v = n.path(key);
        return v.isMissingNode() || v.isNull() || v.asText().isEmpty() ? null : v.asText();
    }

    // ---------------------------------------------------------------- http

    private JsonNode call(String method, String path, @Nullable JsonNode body, Duration timeout) throws IOException, InterruptedException {
        return Provisioning.call(HttpClients.Kind.LOCAL.client(), method, base + path + "?user_id=" + enc(userId), accessToken, body, timeout).orThrow();
    }
}
