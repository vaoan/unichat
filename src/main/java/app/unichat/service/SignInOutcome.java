package app.unichat.service;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

/**
 * How signing in an account by itself from what the vault carries went ({@code matrix/SharedSignIn}): shown in Ajustes →
 * Cuentas, as a toast and as a desktop notice. Never holds a login value.
 *
 * @param account the login's id at the bridge, as the vault names it
 * @param why     the bridge's own words when it failed, with any value it repeated taken out; null when it said none
 */
public record SignInOutcome(Network network, String account, State state, @Nullable String why) {
    /** Where the sign-in is. */
    public enum State { SIGNING_IN, SIGNED_IN, FAILED }
}
