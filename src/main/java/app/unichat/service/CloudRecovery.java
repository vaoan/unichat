package app.unichat.service;

import app.unichat.api.CloudSync;
import org.jspecify.annotations.Nullable;

/** Whether "Recuperar desde la nube" is offered, and its page: every window asks this, none decides it. */
public final class CloudRecovery {
    /** The settings page that recovers ({@code service/pages/RecoverPage}). */
    public static final String PAGE = "recover";

    private CloudRecovery() {}

    /** Whether there's anything to recover into: bridges of its own and a cloud (never the demo). */
    public static boolean offered(ChatService svc, @Nullable CloudSync cloud) {
        return svc.bridgeAccess() != null && cloud != null;
    }
}
