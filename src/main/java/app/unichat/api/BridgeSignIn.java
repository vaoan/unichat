package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/**
 * A bridge's own sign-in, step by step: the bridge says which ways it has and what each step needs, so Unichat never
 * hardcodes them. Blocking calls: off the window's thread.
 */
public interface BridgeSignIn {
    /** A login method offered by the bridge (e.g. WhatsApp "qr" and "phone"). */
    record Flow(String id, String name, String description) {}

    /** One input of a {@code user_input} step. {@code type}: phone_number, 2fa_code, password, username, email, token, url, domain, select, captcha_code. */
    record Field(String type, String id, String name, String description, @Nullable String defaultValue, boolean optional,
                        @Nullable String pattern, List<String> options) {}

    /** Where a cookie-step value comes from; {@code type} is cookie, local_storage, request_header, request_body or special. */
    record Source(String type, String name, @Nullable String cookieDomain) {}

    record CookieField(String id, boolean required, List<Source> sources, @Nullable String pattern) {
        public CookieField(String id, boolean required, List<Source> sources) {
            this(id, required, sources, null);
        }
    }

    record CookieParams(String url, @Nullable String userAgent, List<CookieField> fields, @Nullable String extractJs,
                               @Nullable String waitForUrlPattern) {}

    /** What to show while the bridge waits: {@code type} qr, emoji, code or nothing. */
    record Display(String type, @Nullable String data, @Nullable String imageUrl, boolean canCancel) {}

    /**
     * One step of a login. {@code type}: user_input, cookies, display_and_wait, complete (client_http and webauthn
     * are not supported by Unichat). Exactly the params matching {@code type} are set.
     */
    record Step(String loginId, String type, String stepId, String instructions, List<Field> fields,
                       @Nullable Display display, @Nullable CookieParams cookies, @Nullable String userLoginId) {
        public boolean isComplete() { return "complete".equals(type); }
    }

    /** The bridge refused a request; {@code errcode} like M_FORBIDDEN, message from the bridge. */
    final class BridgeLoginException extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        private final String errcode;
        /** The bridge's HTTP status; 0 when it isn't one (a check of Unichat's own). */
        private final int status;

        public BridgeLoginException(String errcode, String message) {
            this(errcode, message, 0);
        }

        public BridgeLoginException(String errcode, String message, int status) {
            super(message);
            this.errcode = errcode;
            this.status = status;
        }

        public String errcode() { return errcode; }

        /**
         * Whether the bridge refused what it was given (a 4xx), not its own trouble: a 5xx (the network, the bridge), a
         * timeout (408) or a rate limit (429), which go again later.
         */
        public boolean refused() { return status >= 400 && status < 500 && status != 408 && status != 429; }
    }

    /** An account signed in on this bridge; {@code state} like CONNECTED, CONNECTING, BAD_CREDENTIALS. */
    record Account(String id, @Nullable String name, @Nullable String state) {}

    /** The accounts signed in on this bridge. */
    List<Account> accounts() throws IOException, InterruptedException;

    /** The ways this bridge signs in. */
    List<Flow> flows() throws IOException, InterruptedException;

    Step start(String flowId) throws IOException, InterruptedException;

    /** {@code values} for {@code step}'s fields (or cookies), by id. */
    Step submit(Step step, Map<String, String> values) throws IOException, InterruptedException;

    /** Waits for the bridge to move past a step that shows something (a QR code) and waits. */
    Step await(Step step) throws IOException, InterruptedException;

    void cancel(Step step);
}
