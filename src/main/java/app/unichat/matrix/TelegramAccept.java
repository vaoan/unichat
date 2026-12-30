package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.login.BridgeLogin;
import app.unichat.service.Handover;
import app.unichat.support.BoundedMap;
import app.unichat.support.Hashes;
import app.unichat.support.HandoffRequest;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A computer with Telegram letting in what another of the person's computers asks ({@link TelegramAsk}): one step per
 * call, reading the asks addressed here (only the vault's computers can write one) and accepting each new token with
 * this computer's own login, through its patched bridge. While one is open the caller steps again within seconds
 * ({@link #POLL}); an ask is followed for {@link #AT_MOST} from when it was first seen, never after. No token is ever
 * accepted twice, and a refusal is quiet: the next token comes.
 */
final class TelegramAccept {
    /** How soon the next step comes while an ask is open: well within a token's life ({@link TelegramAsk#TOKEN_LIFE}). */
    static final Duration POLL = Duration.ofSeconds(4);
    /** How long one ask is followed here, answered or not. */
    static final Duration AT_MOST = TelegramAsk.ASK_FOR;
    /** A bridge without the patch: the endpoint isn't there. */
    private static final String UNRECOGNIZED = "M_UNRECOGNIZED";
    /** How many asks and tokens are remembered: far more than one ask's tokens. */
    private static final int KEPT = 256;

    private final InstantSource clock;
    /** Each ask followed: when it stops being followed. Over or answered: {@link Instant#MIN}. */
    private final Map<String, Instant> asks = BoundedMap.byAge(KEPT);
    /** The tokens tried here (their hashes), accepted or not: never one twice. */
    private final Set<String> tried = Collections.newSetFromMap(BoundedMap.byAge(KEPT));
    private boolean toldUnpatched;

    TelegramAccept(InstantSource clock) {
        this.clock = clock;
    }

    /**
     * One step: the asks addressed here read, each one's token accepted with {@code loginId} when it's new and still good.
     * True while an ask is open: the next step comes in {@link #POLL}.
     */
    synchronized boolean step(Handover h, BridgeLogin api, String loginId) throws InterruptedException {
        List<HandoffRequest> came;
        try {
            came = h.box().addressedHere();
        } catch (IOException e) {
            return following(); // the vault didn't answer this time: asked again soon while one is open
        }
        Instant now = clock.instant();
        for (HandoffRequest r : came) {
            if (!HandoffRequest.token(r.network(), r.url())) continue;
            Instant stop = asks.computeIfAbsent(r.id(), id -> now.plus(AT_MOST));
            if (!now.isBefore(stop) || !now.isBefore(r.expires()) || !tried.add(Hashes.sha256(r.url()))) continue;
            if (accept(api, loginId, r)) {
                asks.put(r.id(), Instant.MIN);
                h.letIn().accept(r.name());
            }
        }
        asks.replaceAll((id, stop) -> now.isBefore(stop) && came.stream().anyMatch(r -> r.id().equals(id)) ? stop : Instant.MIN);
        return following();
    }

    /** Whether an ask is still followed. */
    private boolean following() {
        return asks.values().stream().anyMatch(stop -> stop.isAfter(clock.instant()));
    }

    /** {@code r}'s token accepted with this computer's login; false, quietly, when it wasn't. */
    private boolean accept(BridgeLogin api, String loginId, HandoffRequest r) throws InterruptedException {
        try {
            api.acceptLoginToken(loginId, r.url());
            return true;
        } catch (BridgeSignIn.BridgeLoginException e) {
            if (UNRECOGNIZED.equals(e.errcode())) {
                asks.put(r.id(), Instant.MIN); // nothing this bridge can do: the next Unichat update brings the patch
                if (!toldUnpatched) System.err.println("Telegram for another computer: this bridge can't accept a login yet (needs the next Unichat update)");
                toldUnpatched = true;
            } else {
                System.err.println("Telegram for another computer: not accepted (" + e.errcode() + ")"); // never the token
            }
            return false;
        } catch (IOException e) {
            System.err.println("Telegram for another computer: not accepted (" + e.getClass().getSimpleName() + ")");
            return false;
        }
    }
}
