package app.unichat.matrix;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.Computer;
import app.unichat.api.VaultView;
import app.unichat.login.BridgeLogin;
import app.unichat.service.Handover;
import app.unichat.service.SignInTexts;
import app.unichat.support.BoundedMap;
import app.unichat.support.Hashes;
import app.unichat.support.HandoffRequest;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A computer with Telegram letting in what another of the person's computers asks ({@link TelegramAsk}): one step per
 * call, reading the asks addressed here (only the vault's computers can write one) and accepting each new token with
 * this computer's own login, through its patched bridge. While one is open the caller steps again within seconds
 * ({@link #POLL}); an ask is followed for {@link #AT_MOST} from when it was first seen here, never after. No token is
 * tried twice, a computer whose file says it has Telegram is never let in, one let in isn't again within {@link #DAY},
 * and no more than {@link #A_DAY} devices are let in a day (whoever gets into the person's storage could write asks):
 * past that it's told once and stops. A refusal is quiet: the next token comes. Every step runs on the one thread of
 * the passes ({@link TelegramHandoff}).
 */
final class TelegramAccept {
    /** How soon the next step comes while an ask is open: well within a token's ~30 s. */
    static final Duration POLL = Duration.ofSeconds(4);
    /** How long one ask is followed here, answered or not. */
    static final Duration AT_MOST = TelegramAsk.ASK_FOR;
    /** How many devices this computer lets in a day, at most: the person's own computers need one each. */
    static final int A_DAY = 3;
    static final Duration DAY = Duration.ofDays(1);
    /** How long an ask not read again is still followed: a read that missed it (its file being written) isn't its end. */
    static final Duration MISSED = Duration.ofSeconds(30);
    /** A bridge without the patch: the endpoint isn't there. */
    private static final String UNRECOGNIZED = "M_UNRECOGNIZED";
    /** How many asks, tokens and computers are remembered: far more than one ask's tokens. */
    private static final int KEPT = 256;
    private static final String LOG = "Telegram for another computer: ";

    private final InstantSource clock;
    /** Each ask followed: when it stops being followed (answered, or nothing this bridge can do: {@link Instant#MIN}), and when it was last read. */
    private final Map<String, Followed> asks = BoundedMap.byAge(KEPT);
    /** The asks whose reading was logged (one line each, however many passes read them). */
    private final Set<String> logged = Collections.newSetFromMap(BoundedMap.byAge(KEPT));
    /** The tokens tried here (their hashes), accepted or refused: never one twice. */
    private final Set<String> tried = Collections.newSetFromMap(BoundedMap.byAge(KEPT));
    /** Each computer let in: when. */
    private final Map<String, Instant> letIn = BoundedMap.byAge(KEPT);
    /** When each of the last day's devices was let in, oldest first. */
    private final Deque<Instant> lately = new ArrayDeque<>();
    /** When the person was last told this computer lets no more in today. */
    private Instant toldFull = Instant.MIN;
    private boolean toldUnpatched;

    private record Followed(Instant stop, Instant seen) {
        Followed seen(Instant now) { return new Followed(stop, now); }

        Followed done() { return new Followed(Instant.MIN, seen); }
    }

    TelegramAccept(InstantSource clock) {
        this.clock = clock;
    }

    /**
     * One step: the asks addressed here read, each one's token accepted with {@code loginId} when it's new and may be.
     * True while an ask is open: the next step comes in {@link #POLL}.
     */
    boolean step(Handover h, BridgeLogin api, String loginId) throws InterruptedException {
        List<HandoffRequest> came;
        try {
            came = h.box().addressedHere();
        } catch (IOException e) {
            return following(clock.instant()); // the vault didn't answer this time: soon again while one is open
        }
        Instant now = clock.instant();
        Set<String> withTelegram = h.others().get().stream().filter(c -> !TelegramAsk.lacksTelegram(c)).map(Computer::machine)
                .collect(Collectors.toSet());
        for (HandoffRequest r : came) {
            if (!HandoffRequest.token(r.network(), r.url())) continue;
            Followed f = follow(r, now);
            String skip = !now.isBefore(f.stop()) ? "over" : withTelegram.contains(r.machine()) ? "its file says it has Telegram"
                    : letInLately(r.machine(), now) ? "let in already today" : null;
            if (logged.add(r.id())) System.err.println(LOG + "ask from " + r.name() + " read" + (skip == null ? "" : " (" + skip + ": not let in)"));
            if (skip != null) continue;
            if (full(now)) {
                tellFull(h, now);
                continue;
            }
            String token = Hashes.sha256(r.url());
            if (!tried.add(token)) continue;
            BridgeLogin.Accepted a = accept(api, loginId, r, token);
            if (a != null) {
                asks.computeIfPresent(r.id(), (id, was) -> was.done());
                letIn.put(r.machine(), now);
                lately.addLast(now);
                System.err.println(LOG + "accepted the login of " + r.name() + (a.passwordPending() ? " (its two-step password is still asked there)" : ""));
                h.tell().accept(SignInTexts.letIn(r.name(), VaultView.label(a.country()), a.passwordPending()));
            }
        }
        return following(now);
    }

    /**
     * Whether {@code came} (the asks addressed here, read while this computer's bridge doesn't answer) are to be looked
     * at again soon: each followed from when it was first seen, for {@link #AT_MOST} at most, whatever its own end says.
     */
    boolean waiting(List<HandoffRequest> came) {
        Instant now = clock.instant();
        for (HandoffRequest r : came) {
            if (HandoffRequest.token(r.network(), r.url())) follow(r, now);
        }
        return following(now);
    }

    private Followed follow(HandoffRequest r, Instant now) {
        return asks.compute(r.id(), (id, was) -> was == null ? new Followed(now.plus(AT_MOST), now) : was.seen(now));
    }

    /** Whether an ask is still followed: not over, and read lately. */
    private boolean following(Instant now) {
        return asks.values().stream().anyMatch(f -> f.stop().isAfter(now) && now.isBefore(f.seen().plus(MISSED)));
    }

    private boolean letInLately(String machine, Instant now) {
        Instant at = letIn.get(machine);
        return at != null && now.isBefore(at.plus(DAY));
    }

    /** Whether the day's devices are all let in. */
    private boolean full(Instant now) {
        while (!lately.isEmpty() && !now.isBefore(lately.peekFirst().plus(DAY))) lately.removeFirst();
        return lately.size() >= A_DAY;
    }

    private void tellFull(Handover h, Instant now) {
        if (now.isBefore(toldFull.plus(DAY))) return;
        toldFull = now;
        System.err.println(LOG + A_DAY + " devices let in today already: no more until tomorrow");
        h.tell().accept(SignInTexts.letInCapped(A_DAY));
    }

    /**
     * {@code r}'s token accepted with this computer's login and what Telegram says of the device; null, quietly, when it
     * wasn't. The bridge's own trouble (a 5xx, no answer: restarting) leaves the token to be tried again at the next
     * step ({@code token}, its hash, forgotten); only Telegram's refusal of it is final.
     */
    private BridgeLogin.@org.jspecify.annotations.Nullable Accepted accept(BridgeLogin api, String loginId, HandoffRequest r, String token)
            throws InterruptedException {
        try {
            return api.acceptLoginToken(loginId, r.url());
        } catch (BridgeSignIn.BridgeLoginException e) {
            if (UNRECOGNIZED.equals(e.errcode())) {
                asks.computeIfPresent(r.id(), (id, was) -> was.done()); // nothing this bridge can do: the next Unichat update brings the patch
                if (!toldUnpatched) System.err.println(LOG + "this bridge can't accept a login yet (needs the next Unichat update)");
                toldUnpatched = true;
            } else if (e.refused()) {
                System.err.println(LOG + "not accepted (" + e.errcode() + ")"); // never the token
            } else {
                tried.remove(token);
                System.err.println(LOG + "the bridge couldn't take it now (" + e.errcode() + "): tried again in seconds");
            }
            return null;
        } catch (IOException e) {
            tried.remove(token);
            System.err.println(LOG + "the bridge didn't answer (" + e.getClass().getSimpleName() + "): tried again in seconds");
            return null;
        }
    }
}
