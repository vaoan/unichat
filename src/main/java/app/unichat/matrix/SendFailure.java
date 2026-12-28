package app.unichat.matrix;

import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a bridge's failed {@code com.beeper.message_send_status} means for the message. mautrix's statuses: SUCCESS,
 * PENDING, FAIL_RETRIABLE (it may go through if sent again: mautrix-discord v0.7.8's (as v0.7.7's) {@code errorToStatusReason} gives
 * it to timeouts, a reset connection, 502/503/504 and any error it doesn't know; bridgev2's {@code WrapErrorInStatus}
 * to any unwrapped error) and FAIL_PERMANENT (the network said no: unsupported media, too big, no permission). The
 * reason says little ({@code m.event_not_handled} for most), so the bridge's own error text ({@code error}, bridgev2's
 * {@code internal_error}) decides the rest. Pure.
 */
enum SendFailure {
    /** The bridge wasn't connected yet ("user is not logged in", FAIL_PERMANENT, as Unichat restarted its bridges). */
    NOT_READY,
    /** The network couldn't be reached (a Wi-Fi change: "read tcp …: connection reset by peer"). */
    NETWORK,
    /** The network refused it: sending it again would fail the same way. */
    REFUSED;

    /**
     * Go's words (and Windows', through Go: {@code wsarecv}, {@code connectex}, "forcibly closed") for a connection that
     * didn't happen or broke: unmistakable, so even a FAIL_PERMANENT with them is the network not being there.
     */
    private static final Pattern CONNECTION = Pattern.compile("connection reset|connection refused|broken pipe|"
            + "dial tcp|websocket dial|read tcp|write tcp|wsarecv|wsasend|connectex|forcibly closed|no such host|"
            + "tls handshake|network is unreachable|no route to host|connection (?:closed|aborted)", Pattern.CASE_INSENSITIVE);
    /**
     * The bridge not connected yet. Looser words (EOF, timeout) aren't read at all: a conversion's refusal carries them
     * too ("unexpected EOF" from ffmpeg), so they count only through FAIL_RETRIABLE.
     */
    private static final Pattern NOT_LOGGED_IN = Pattern.compile("not logged in", Pattern.CASE_INSENSITIVE);
    /** The notice of a message (not an edit's, a reaction's or a redaction's, which nothing sends again) not bridged. */
    private static final Pattern MESSAGE_NOTICE = Pattern.compile("^⚠️? Your message (may not have been|was not) bridged: (.*)$",
            Pattern.DOTALL);

    /** What a send status says, or null when it isn't a failure. */
    static @Nullable SendFailure of(JsonNode content) {
        String status = String.valueOf(content.path("status").asText(""));
        if (!status.startsWith("FAIL")) return null;
        String error = content.path("error").asText("") + " " + content.path("internal_error").asText("") + " "
                + content.path("message").asText("");
        if (NOT_LOGGED_IN.matcher(error).find()) return NOT_READY;
        return "FAIL_RETRIABLE".equals(status) || CONNECTION.matcher(error).find() ? NETWORK : REFUSED;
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
        else if (failure != null) t.setStatus(MessageStatus.FAILED, failure == NETWORK ? mayNotHaveGone(network)
                : failure.goesAgain() ? noConnection(network) : null);
        else if ("SUCCESS".equals(status) && (was == MessageStatus.FAILED || was == MessageStatus.SENDING)) t.setStatus(MessageStatus.SENT);
        return t.status() != was || !Objects.equals(note, t.sendNote());
    }

    /** "Couldn't send: no connection to Discord". */
    static String noConnection(Network network) {
        return I18n.t("send.failedNoConnection", network.displayName());
    }

    /** "The connection to Discord was lost: this may not have been sent": it may have, so the person looks first. */
    static String mayNotHaveGone(Network network) {
        return I18n.t("send.mayNotHaveGone", network.displayName());
    }

    /** "Couldn't send: sign in to Discord again": the account was logged out, waiting won't bring it back. */
    static String loggedOut(Network network) {
        return I18n.t("send.failedLoggedOut", network.displayName());
    }

    /**
     * Whether a bridge notice's text is the one for a message of ours the network wasn't there for ("⚠ Your message may
     * not have been bridged: Post \"https://discord.com/…\": read tcp …: connection reset"): Go's error as it is, which
     * the message's own note says in the person's words instead. "May not have been" is what mautrix-discord and
     * bridgev2 say only for what they mark FAIL_RETRIABLE (a timeout, a broken connection, an error they don't know),
     * which goes again. A refusal ("was not bridged: unsupported media") and an edit's, reaction's or redaction's notice
     * stay: nothing else says why. Who sent it is {@link SendStatusSync#hidden}'s to check.
     */
    static boolean networkNoticeText(@Nullable String body) {
        if (body == null) return false;
        Matcher m = MESSAGE_NOTICE.matcher(body);
        if (!m.matches()) return false;
        String why = m.group(2);
        return "may not have been".equals(m.group(1)) || CONNECTION.matcher(why).find() || NOT_LOGGED_IN.matcher(why).find();
    }
}
