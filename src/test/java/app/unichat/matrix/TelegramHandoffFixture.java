package app.unichat.matrix;

import app.unichat.api.Computer;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.service.SignInOutcome;
import app.unichat.settings.Settings;
import app.unichat.support.HandoffBox;
import app.unichat.support.HandoffRequest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;


/**
 * What the hand-over tests share: two computers of the person's, each with its own (fake) Telegram bridge and its
 * passes, asking each other through a vault both read and write (in memory, as {@code cloud/Handoffs} keeps it).
 */
class TelegramHandoffFixture {
    static final String DESK = "3d8c5b5a-2f3e-4e2a-9c73-8b4f9e3a4d66";
    static final String LAPTOP = "2c7b4a4f-1e2d-4d1f-8b62-7a3e8d2f3c55";
    static final Instant SEEN = Instant.parse("2026-12-30T09:00:00Z");
    static final Computer DESK_WITH_TELEGRAM = new Computer(DESK, "Escritorio", SEEN, List.of(new Computer.Signed("telegram", "@ana", true, "777")));
    static final Computer LAPTOP_WITHOUT = new Computer(LAPTOP, "Portátil", SEEN, List.of(new Computer.Signed("whatsapp", "Casa", true)));

    final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-12-30T10:00:00Z"));
    final InstantSource clock = new InstantSource() {
        @Override public Instant instant() { return now.get(); }
    };
    /** The vault both computers ask through: each one's ask by its machine. */
    final Map<String, HandoffRequest> vault = new ConcurrentHashMap<>();
    private final List<AutoCloseable> closing = new ArrayList<>();
    private @Nullable String offWas;

    @FunctionalInterface
    interface Posting {
        void run() throws IOException;
    }

    /** One computer: its bridge, its passes, and what it said. */
    final class Side {
        final FakeTelegramBridge bridge = new FakeTelegramBridge();
        final List<SignInOutcome> lines = new CopyOnWriteArrayList<>();
        final List<SignInOutcome> ended = new CopyOnWriteArrayList<>();
        final List<String> told = new CopyOnWriteArrayList<>();
        /** The login step left for the person: Telegram's two-step password, typed here. */
        final AtomicReference<app.unichat.api.BridgeSignIn.@Nullable Step> pending = new AtomicReference<>();
        final AtomicInteger prepared = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();
        volatile boolean bridgeStarts = true;
        volatile boolean vaultOpen = true;
        /** What every vault call fails with meanwhile (a round holding it, the account down); null: none. */
        volatile @Nullable IOException vaultTrouble;
        final TelegramHandoff handoff;
        /** When each pass asked for the next, and the pass itself. */
        final List<Duration> waits = new CopyOnWriteArrayList<>();
        final List<Runnable> passes = new CopyOnWriteArrayList<>();
        /** Runs as each ask goes up, before it's in the vault. */
        volatile Posting onPost = () -> { };

        Side(String machine, String name, List<Computer> others) throws IOException {
            this(machine, name, others, Duration.ZERO);
        }

        /** {@code behind}: how far this computer's clock is behind the other's. */
        Side(String machine, String name, List<Computer> others, Duration behind) throws IOException {
            closing.add(bridge);
            TelegramAsk.Lines shown = new TelegramAsk.Lines() {
                @Override public void tell(SignInOutcome o) {
                    lines.removeIf(l -> l.account().equals(o.account()));
                    lines.add(o);
                }

                @Override public void untell(Network n, String account) { lines.removeIf(l -> l.account().equals(account)); }

                @Override public void password(app.unichat.api.BridgeSignIn.Step step) { pending.set(step); }
            };
            handoff = new TelegramHandoff(n -> n == Network.TELEGRAM ? bridge.api() : null, n -> {
                prepared.incrementAndGet();
                if (!bridgeStarts) throw new IOException("Telegram's keys are missing");
            }, new TelegramAsk(shown, () -> now.get().minus(behind), new KeptAnswers(clock)), new TelegramAccept(clock), (wait, pass) -> {
                waits.add(wait);
                passes.add(pass);
            });
            handoff.use(new Handover(box(machine, name), () -> others, ended::add, told::add));
        }

        HandoffBox box(String machine, String name) {
            return new HandoffBox() {
                @Override public void post(HandoffRequest ask) throws IOException {
                    open();
                    onPost.run();
                    vault.put(machine, ask.from(machine, name));
                }

                @Override public void withdraw() throws IOException {
                    open();
                    vault.remove(machine);
                }

                @Override public boolean anyAsked() throws IOException {
                    open();
                    return vault.keySet().stream().anyMatch(m -> !m.equals(machine));
                }

                @Override public List<HandoffRequest> addressedHere() throws IOException {
                    open();
                    reads.incrementAndGet();
                    return vault.values().stream().filter(r -> r.to().equals(machine) && now.get().isBefore(r.until())).toList();
                }

                private void open() throws IOException {
                    // As Handoffs waits for its vault job: an interrupted thread's call fails at once.
                    if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException("Interrupted");
                    if (!vaultOpen) throw new HandoffBox.Closed(); // as Handoffs says it
                    IOException trouble = vaultTrouble;
                    if (trouble != null) throw trouble;
                }
            };
        }

        Duration pass() {
            try {
                return handoff.pass();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
        }

        long requests(String path) {
            return bridge.requests.stream().filter(r -> r.contains(path)).count();
        }
    }

    @BeforeEach
    void off() {
        offWas = Settings.get().getString(TelegramHandoff.OFF);
        Settings.get().set(TelegramHandoff.OFF, null);
    }

    @AfterEach
    void close() throws Exception {
        for (AutoCloseable c : closing) c.close(); // NOPMD: CloseResource, each bridge closed here, after its test
        Settings.get().set(TelegramHandoff.OFF, offWas);
    }

    /** The laptop, without Telegram, and the desk, with it: each wait of the laptop's QR login is a turn of the desk's. */
    Side[] laptopAndDesk() throws IOException {
        Side laptop = new Side(LAPTOP, "Portátil", List.of(DESK_WITH_TELEGRAM));
        Side desk = new Side(DESK, "Escritorio", List.of(LAPTOP_WITHOUT));
        desk.bridge.signedIn = true;
        laptop.bridge.taken = desk.bridge.accepted::contains;
        laptop.bridge.onWait = turnOf(desk);
        return new Side[] {laptop, desk};
    }

    /** A wait of the asking computer's QR login: the other's turn, then a token's life goes by (none is answered forever). */
    Runnable turnOf(Side other) {
        return () -> {
            other.pass();
            now.set(now.get().plusSeconds(27));
        };
    }

    static final String THIRD = "4e9d6c6b-3a4f-4f3b-8d84-9c5a0f4b5e77";
    static final String FOURTH = "5fae7d7c-4b50-4a4c-9e95-ad6b1a5c6f88";
    static final String FIFTH = "6abf8e8d-5c61-4b5d-8fa6-be7c2b6d7a99";
    static final String ASK_ID = "5e1f0a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b";

    /** An ask of {@code machine}'s for the desk, as the vault names it, open for an hour. */
    HandoffRequest askOf(String machine, String id, int token) {
        return new HandoffRequest(id, machine, "Portátil", "telegram", DESK, FakeTelegramBridge.token(token), now.get().plus(Duration.ofHours(1)));
    }

    Side desk(List<Computer> others) throws IOException {
        Side desk = new Side(DESK, "Escritorio", others);
        desk.bridge.signedIn = true;
        return desk;
    }

}
