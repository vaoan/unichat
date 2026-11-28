package app.unichat.matrix;

import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * What a bridge's failed {@code com.beeper.message_send_status} means for the message. mautrix's statuses: SUCCESS,
 * PENDING, FAIL_RETRIABLE (it may go through if sent again: mautrix-discord gives it to timeouts, a reset connection,
 * 502/503/504 and any error it doesn't know, bridgev2 to any unwrapped error) and FAIL_PERMANENT (the network said no:
 * unsupported media, too big, no permission). The reason says little ({@code m.event_not_handled} for most), so the
 * bridge's own error text ({@code error}, bridgev2's {@code internal_error}) decides the rest. Pure.
 */
enum SendFailure {
    /** The bridge wasn't connected yet ("user is not logged in", FAIL_PERMANENT, as Unichat restarted its bridges). */
    NOT_READY,
    /** The network couldn't be reached (a Wi-Fi change: "read tcp …: connection reset by peer"). */
    NETWORK,
    /** The network refused it: sending it again would fail the same way. */
    REFUSED;

    /** Go's and the JDK's words for a connection that didn't happen or broke; a bridge's error is Go's text as it is. */
    private static final Pattern NETWORK_ERROR = Pattern.compile("connection reset|connection refused|broken pipe|"
            + "dial tcp|websocket dial|i/o timeout|timed? ?out|deadline exceeded|\\beof\\b|no such host|tls handshake|"
            + "network is unreachable|no route to host|connection (?:closed|aborted)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_LOGGED_IN = Pattern.compile("not logged in", Pattern.CASE_INSENSITIVE);

    /** What a send status says, or null when it isn't a failure. */
    static @Nullable SendFailure of(JsonNode content) {
        String status = String.valueOf(content.path("status").asText(""));
        if (!status.startsWith("FAIL")) return null;
        String error = content.path("error").asText("") + " " + content.path("internal_error").asText("") + " "
                + content.path("message").asText("");
        if (NOT_LOGGED_IN.matcher(error).find()) return NOT_READY;
        return "FAIL_RETRIABLE".equals(status) || NETWORK_ERROR.matcher(error).find() ? NETWORK : REFUSED;
    }

    /** Whether it may go through if sent again. */
    boolean goesAgain() {
        return this != REFUSED;
    }

    /**
     * Shows a status on {@code t}, one of ours: going again, it's sending, waiting for the connection; not going again,
     * failed, with the reason in the person's words for a connection that wasn't there (a refusal's is the bridge's
     * notice); a success undoes either. Whether anything changed.
     */
    static boolean show(Message t, @Nullable SendFailure failure, String status, boolean again, Network network) {
        MessageStatus was = t.status();
        String note = t.sendNote();
        if (again) t.setStatus(MessageStatus.SENDING, I18n.t("send.waitingForConnection"));
        else if (failure != null) t.setStatus(MessageStatus.FAILED, failure.goesAgain() ? noConnection(network) : null);
        else if ("SUCCESS".equals(status) && (was == MessageStatus.FAILED || was == MessageStatus.SENDING)) t.setStatus(MessageStatus.SENT);
        return t.status() != was || !Objects.equals(note, t.sendNote());
    }

    /** "Couldn't send: no connection to Discord". */
    static String noConnection(Network network) {
        return I18n.t("send.failedNoConnection", network.displayName());
    }

    /** Whether a bridge's error text is the network not being reached. */
    static boolean networkError(String error) {
        return NETWORK_ERROR.matcher(error).find();
    }

    /**
     * The bridge's notice for a message of ours it couldn't send because the network wasn't there ("⚠ Your message may
     * not have been bridged: Post \"https://discord.com/…\": read tcp …: connection reset"): Go's error as it is, which
     * the message's own note says in the person's words instead. "May not have been" is what both mautrix-discord and
     * bridgev2 say only when it timed out or the connection broke. A refusal ("was not bridged: unsupported media")
     * stays: it's the only place that says why.
     */
    static boolean networkNotice(@Nullable String msgtype, @Nullable String body) {
        if (!"m.notice".equals(msgtype) || body == null) return false;
        int colon = body.indexOf("bridged: ");
        if (!body.startsWith("⚠") || colon < 0 || !body.contains("Your ")) return false;
        String why = body.substring(colon + "bridged: ".length());
        return body.contains(" may not have been bridged") || networkError(why) || NOT_LOGGED_IN.matcher(why).find();
    }
}
