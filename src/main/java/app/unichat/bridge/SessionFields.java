package app.unichat.bridge;

import app.unichat.model.Network;
import java.util.Arrays;

import app.unichat.support.DiscordTokens;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which login values each cookie/token bridge keeps and which login step field each one fills, so another computer can
 * sign in with them (the table in {@code server/CLAUDE.md}, "Shared sessions (second computer)"). {@code server} reads
 * with it, {@code matrix} submits with it. Values are live secrets: nothing here logs or prints one.
 *
 * <p>Never shared: Google Messages (one web session at a time) and the device networks (WhatsApp, Telegram, Signal: the
 * account is a linked device with keys of its own); each computer links those again.
 */
public final class SessionFields {
    private SessionFields() {}

    /** The bridges whose sessions travel: exactly the spike's replayable ones ({@link Network#sessionShared()}). */
    public static final List<String> BRIDGES = Arrays.stream(Network.values()).filter(Network::sessionShared).map(Network::protocolId).toList();

    /**
     * Not a step field: Messenger's flow ({@code messenger}) when the login was made there, since its cookies are
     * messenger.com's and Facebook's flow wouldn't take them. Absent means the bridge's own flow ({@link #flow(String)}).
     */
    public static final String FLOW = "flow";

    /**
     * A step that may come after the values are submitted.
     *
     * @param typedByThePerson true when only the person can fill it (X Chat's PIN, never stored); false when it's
     *                         submitted empty to skip it (Meta's encrypted-history PIN)
     */
    public record FollowUp(String stepId, String fieldId, boolean typedByThePerson) {}

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_BYTES = 8 * 1024;
    private static final List<String> INSTAGRAM = List.of("sessionid", "csrftoken", "ds_user_id", "mid", "ig_did");
    private static final List<String> FACEBOOK = List.of("xs", "c_user", "datr");
    private static final String LINKEDIN_HEADER = "fi.mau.linkedin.login.cookie_header";
    private static final String LINKEDIN_TRACK = "fi.mau.linkedin.login.x_li_track";
    private static final String LINKEDIN_PAGE = "fi.mau.linkedin.login.x_li_page_instance";
    private static final Map<String, Set<String>> FIELDS = Map.of(
            "discord", Set.of("token"),
            "twitter", Set.of("ct0", "auth_token"),
            "instagram", Set.copyOf(INSTAGRAM),
            "facebook", Set.of("xs", "c_user", "datr", FLOW),
            "linkedin", Set.of(LINKEDIN_HEADER, LINKEDIN_TRACK, LINKEDIN_PAGE),
            "slack", Set.of("auth_token", "cookie_token"));
    /** Fields that hold a whole header, where {@code ;} and spaces belong; every other one is a single cookie or token. */
    private static final Set<String> HEADERS = Set.of(LINKEDIN_HEADER, LINKEDIN_TRACK, LINKEDIN_PAGE);
    private static final Pattern ONE_TOKEN = Pattern.compile("[^\\s;]+");
    private static final Pattern JSESSIONID = Pattern.compile("\\bJSESSIONID=[^;]+");
    private static final Pattern LI_AT = Pattern.compile("(?:^|;)\\s*li_at=([^;]+)");
    /** The field that says which session it is, per bridge; the others (a CSRF token, a page id) renew on their own. */
    private static final Map<String, String> IDENTITY = Map.of("discord", "token", "twitter", "auth_token", "instagram", "sessionid",
            "facebook", "xs", "slack", "auth_token");

    /**
     * The secret that says which session {@code fields} are (Instagram's {@code sessionid}, Facebook's {@code xs},
     * LinkedIn's {@code li_at} in its header...), null when they hold none: two computers with the same one are signed in
     * with the same session, whatever else of theirs a site renewed.
     */
    public static @Nullable String identity(String bridge, Map<String, String> fields) {
        if ("linkedin".equals(bridge)) {
            Matcher m = LI_AT.matcher(fields.getOrDefault(LINKEDIN_HEADER, ""));
            return m.find() ? m.group(1).trim() : null;
        }
        String field = IDENTITY.get(bridge);
        String v = field == null ? null : fields.get(field);
        return v == null || v.isEmpty() ? null : v;
    }

    /**
     * {@code bridge}'s web cookies among a login's {@code fields} (Instagram's for instagram.com, Facebook's for
     * facebook.com), by name: only its cookies, each a valid value, with the one that says which login it is; empty for
     * any other network, a login without it, or a Messenger login (its cookies are messenger.com's). For a download of
     * that site's link ({@code autosave/LinkCookies}).
     */
    public static Optional<Map<String, String>> webCookies(String bridge, Map<String, String> fields) {
        List<String> names = switch (bridge) {
            case "instagram" -> INSTAGRAM;
            case "facebook" -> FACEBOOK;
            default -> List.of();
        };
        if (names.isEmpty() || "messenger".equals(fields.get(FLOW)) || identity(bridge, fields) == null) return Optional.empty();
        Map<String, String> out = new LinkedHashMap<>();
        for (String n : names) {
            String v = fields.get(n);
            if (v != null && valid(bridge, n, v)) out.put(n, v);
        }
        return out.containsKey(IDENTITY.get(bridge)) ? Optional.of(Map.copyOf(out)) : Optional.empty();
    }

    /** Whether {@code bridge}'s sessions are shared with the person's other computers. */
    public static boolean shared(String bridge) {
        return BRIDGES.contains(bridge);
    }

    /**
     * The bridge's own login flow ({@code /v3/login/start/<flow>}); empty for Discord, signed in with a bot command.
     * Facebook's sessions may name Messenger's instead: {@link #flow(String, Map)}.
     */
    public static Optional<String> flow(String bridge) {
        return Optional.ofNullable(switch (bridge) {
            case "instagram" -> "instagram";
            case "facebook" -> "facebook";
            case "twitter", "linkedin" -> "cookies";
            case "slack" -> "token";
            default -> null;
        });
    }

    /** The flow one session is submitted through: its own choice ({@link #FLOW}) when it has one. */
    public static Optional<String> flow(String bridge, Map<String, String> fields) {
        String own = fields.get(FLOW);
        return own != null && valid(bridge, FLOW, own) ? Optional.of(own) : flow(bridge);
    }

    /** The step after the values, if the bridge may ask one. */
    public static Optional<FollowUp> followUp(String bridge) {
        return switch (bridge) {
            case "twitter" -> Optional.of(new FollowUp("fi.mau.twitter.login.juicebox_pin", "pin", true));
            case "facebook" -> Optional.of(new FollowUp("fi.mau.meta.history_pin", "pin", false));
            default -> Optional.empty();
        };
    }

    /**
     * A bridgev2 login's values ({@code user_login.metadata}), as step field id → value; empty when the bridge isn't
     * shared, the values aren't all there (Meta's erased cookies) or one couldn't be submitted.
     */
    public static Optional<Map<String, String>> fromMetadata(String bridge, String metadataJson) {
        if (!shared(bridge)) return Optional.empty();
        JsonNode m;
        try {
            m = JSON.readTree(metadataJson);
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
        if (m == null || !m.isObject()) return Optional.empty();
        @Nullable Map<String, String> out = switch (bridge) {
            case "instagram" -> named(m.path("cookies"), INSTAGRAM);
            case "facebook" -> facebook(m);
            case "twitter" -> twitter(m.path("cookies").asText(""));
            case "slack" -> slack(m);
            case "linkedin" -> linkedin(m);
            default -> null;
        };
        return checked(bridge, out);
    }

    /** Legacy Discord's {@code "user".discord_token}: a user token only (a {@code Bot }/{@code Bearer } one isn't the person's). */
    public static Optional<Map<String, String>> fromLegacyDiscordToken(String token) {
        return checked("discord", Map.of("token", token));
    }

    /**
     * Whether {@code value} may be submitted as {@code bridge}'s field {@code fieldId}: one of that bridge's fields, one
     * line without control characters, at most 8 KiB, a single cookie or token where the field is one, and Discord's
     * token shape.
     */
    public static boolean valid(String bridge, String fieldId, String value) {
        Set<String> fields = FIELDS.get(bridge);
        if (fields == null || !fields.contains(fieldId) || value.isEmpty()) return false;
        if (value.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            int type = Character.getType(c);
            if (Character.isISOControl(c) || type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR) return false;
        }
        if (fieldId.equals(FLOW)) return value.equals("messenger") || value.equals("facebook");
        if (bridge.equals("discord")) return DiscordTokens.isUserToken(value);
        return HEADERS.contains(fieldId) || ONE_TOKEN.matcher(value).matches();
    }

    private static Optional<Map<String, String>> checked(String bridge, @Nullable Map<String, String> fields) {
        if (fields == null || fields.isEmpty()) return Optional.empty();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (!valid(bridge, e.getKey(), e.getValue())) return Optional.empty();
        }
        return Optional.of(Map.copyOf(fields));
    }

    /** Each of {@code names} from a JSON object of name → value; null when one is missing. */
    private static @Nullable Map<String, String> named(JsonNode object, List<String> names) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String n : names) {
            JsonNode v = object.get(n);
            if (v == null || !v.isTextual()) return null;
            out.put(n, v.asText());
        }
        return out;
    }

    private static @Nullable Map<String, String> facebook(JsonNode m) {
        String platform = m.path("platform").asText("");
        if (!Set.of("facebook", "facebook-tor", "messenger").contains(platform)) return null;
        Map<String, String> out = named(m.path("cookies"), FACEBOOK);
        if (out != null && platform.equals("messenger")) out.put(FLOW, "messenger");
        return out;
    }

    private static @Nullable Map<String, String> twitter(String cookies) {
        Map<String, String> jar = new LinkedHashMap<>();
        for (String part : cookies.split(";", -1)) {
            int eq = part.indexOf('=');
            if (eq > 0) jar.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
        }
        String ct0 = jar.get("ct0");
        String auth = jar.get("auth_token");
        return ct0 == null || auth == null ? null : Map.of("ct0", ct0, "auth_token", auth);
    }

    private static @Nullable Map<String, String> slack(JsonNode m) {
        String token = m.path("token").asText("");
        String cookie = m.path("cookie_token").asText("");
        return token.isEmpty() || cookie.isEmpty() ? null : Map.of("auth_token", token, "cookie_token", cookie);
    }

    private static @Nullable Map<String, String> linkedin(JsonNode m) {
        // Signed in as a browser of its own (a bot login): the fields don't carry it, and LinkedIn cancels a session
        // used as another one, on every computer.
        if (!m.path("browser_headers").isEmpty()) return null;
        JsonNode cookies = m.path("cookies");
        String header;
        if (cookies.isTextual()) {
            header = cookies.asText();
        } else if (cookies.isArray()) {
            List<String> parts = new ArrayList<>();
            for (JsonNode c : cookies) {
                String name = either(c, "Name", "name");
                String value = either(c, "Value", "value");
                if (name.isEmpty()) continue;
                boolean quoted = c.path("Quoted").asBoolean(false) || c.path("quoted").asBoolean(false);
                parts.add(name + "=" + (quoted ? "\"" + value + "\"" : value));
            }
            header = String.join("; ", parts);
        } else {
            return null;
        }
        String track = m.path("x_li_track").asText("");
        String page = m.path("x_li_page_instance").asText("");
        if (!JSESSIONID.matcher(header).find() || track.isEmpty() || page.isEmpty()) return null;
        return Map.of(LINKEDIN_HEADER, header, LINKEDIN_TRACK, track, LINKEDIN_PAGE, page);
    }

    /** The bridge writes Go's field names ({@code Name}); a lower-case one is read too. */
    private static String either(JsonNode c, String name, String lower) {
        JsonNode v = c.has(name) ? c.get(name) : c.get(lower);
        return v == null ? "" : v.asText("");
    }
}
