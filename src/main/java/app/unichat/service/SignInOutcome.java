package app.unichat.service;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

/**
 * How signing in an account by itself from what the vault carries went ({@code matrix/SharedSignIn}): shown in Ajustes →
 * Cuentas, as a toast and as a desktop notice. Never holds a login value nor a PIN.
 *
 * @param account the login's id at the bridge, as the vault names it
 * @param why     why it failed (never null then: the plain reason when none was given), or the bridge's own words when it
 *                refused a PIN, with any value it repeated taken out; null otherwise
 * @param name    the account's readable name, when the bridge gives one
 * @param from    the person's other computer it's being let in from (Telegram, {@code matrix/TelegramAsk}); null when from
 *                the vault's values
 */
public record SignInOutcome(Network network, String account, State state, @Nullable String why, @Nullable String name,
                            @Nullable String from) {
    /** A failure always says why: one said without its own reason gets the plain one, in the person's words. */
    public SignInOutcome {
        if (state == State.FAILED && (why == null || why.isBlank())) why = app.unichat.support.I18n.t("sharedSignIn.noReason");
    }

    /** Where the sign-in is. */
    public enum State {
        SIGNING_IN, SIGNED_IN, FAILED,
        /** Signed in up to a PIN only the person knows (X Chat's): the login waits for it. */
        NEEDS_PIN,
        /**
         * Let in up to Telegram's two-step password, which only the person knows and none kept could answer: the login
         * waits for it at Telegram's sign-in ({@code SignsInShared.leftAt}).
         */
        NEEDS_PASSWORD;

        /**
         * Whether the person's way on is the network's own sign-in, said with why (a failure; Telegram's password, typed
         * at its sign-in): warned of, with its reason and a button to that sign-in.
         */
        public boolean goesToItsSignIn() {
            return this == FAILED || this == NEEDS_PASSWORD;
        }

        /** Whether the login waits for something only the person can type (a PIN, a password). */
        public boolean waitsForThePerson() {
            return this == NEEDS_PIN || this == NEEDS_PASSWORD;
        }
    }

    public SignInOutcome(Network network, String account, State state, @Nullable String why) {
        this(network, account, state, why, null, null);
    }

    public SignInOutcome(Network network, String account, State state, @Nullable String why, @Nullable String name) {
        this(network, account, state, why, name, null);
    }

    /** What the person calls the account: its name, else its id. */
    public String shown() {
        String n = name;
        return n == null || n.isBlank() ? account : n;
    }
}
