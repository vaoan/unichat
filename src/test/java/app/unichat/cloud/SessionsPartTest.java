package app.unichat.cloud;

import app.unichat.api.CloudSync;

import app.unichat.Present;
import app.unichat.settings.Settings;
import app.unichat.support.SharedSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The vault's {@code sessions} part: each cookie/token network's login values, sealed, merged between the person's
 * computers by the later {@code at}, with removals that a computer still signed in never undoes. Every value here is
 * made up.
 */
class SessionsPartTest {
    private static final String SEALED = Vault.ROOT + "/Settings/unichat-sessions.json";
    private static final String PLAIN = CloudSync.Part.SESSIONS.path();
    private static final String X = "twitter/1500";
    private static final String IG = "instagram/42";
    private static final Instant T = Instant.parse("2026-12-01T10:00:00Z");

    @TempDir
    Path dir;

    private static SharedSession login(String bridge, String account, String value) {
        return new SharedSession(bridge, account, Instant.EPOCH, false, Map.of("cookie", value));
    }

    private static SharedSession notWorking(String bridge, String account) {
        return new SharedSession(bridge, account, Instant.EPOCH, false, Map.of());
    }

    private static Map<String, List<SharedSession>> x(SharedSession... logins) {
        return Map.of("twitter", List.of(logins));
    }

    /** A fixture whose vault another computer made and this one opened. */
    private VaultFixture open(Path at) throws IOException, Vault.Exists, InterruptedException, ExecutionException {
        VaultFixture f = new VaultFixture(at);
        f.openHere(f.otherComputerMadeIt(null));
        return f;
    }

    private static void round(VaultFixture f) throws InterruptedException, ExecutionException {
        assertEquals(CloudSync.VaultState.OPEN, f.cloud().syncNow().get().vault());
    }

    @Test
    void aWorkingSessionGoesUpSealedOnly() throws Exception {
        try (VaultFixture f = open(dir)) {
            f.sessionsHere(x(login("twitter", "1500", "valor-inventado-1")));
            round(f);
            SharedSession up = Present.of(f.vaultSessions().get(X));
            assertEquals(Map.of("cookie", "valor-inventado-1"), up.fields());
            assertFalse(up.gone());
            Map<String, byte[]> files = f.files();
            assertTrue(files.containsKey(SEALED), "sealed in the vault");
            assertFalse(files.containsKey(PLAIN), "never plain");
            files.forEach((p, b) -> assertFalse(new String(b, StandardCharsets.ISO_8859_1).contains("valor-inventado"), "no value readable: " + p));
            Path kept = f.data().resolve(SessionsPart.FILE);
            assertTrue(Files.exists(kept), "kept here");
            if (Files.getFileStore(kept).supportsFileAttributeView("posix")) {
                assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE), Files.getPosixFilePermissions(kept),
                    "readable by this account alone");
            }
        }
    }

    /**
     * With the vault's sessions go this computer's own values as the round read them, by their hash: what the sign-in
     * compares, so one signed in here with other values takes the vault's. Not read again after: a rotation since is
     * the next round's, which the vault takes as newer.
     */
    @Test
    void thisComputersValuesAsTheRoundReadThemGoWithTheVaults() throws Exception {
        try (VaultFixture f = open(dir)) {
            SharedSession mine = new SharedSession("instagram", "42", T, false, Map.of("sessionid", "mio-inventado"));
            SharedSession theirs = new SharedSession("instagram", "42", T.plusSeconds(60), false, Map.of("sessionid", "otro-inventado"));
            f.sessionsHere(Map.of("instagram", List.of(mine)));
            f.sessionsFrom(VaultFixture.OTHER, List.of(theirs));
            round(f);
            assertEquals(List.of(Map.of(mine.key(), mine.valuesHash())), f.ownArrived());
        }
    }

    @Test
    void anotherComputersSessionArrives() throws Exception {
        try (VaultFixture f = open(dir)) {
            SharedSession theirs = new SharedSession("instagram", "42", T, false, Map.of("sessionid", "otro-inventado"));
            f.sessionsFrom(VaultFixture.OTHER, List.of(theirs));
            round(f);
            assertEquals(List.of(List.of(theirs)), f.sessionsArrived(), "handed on");
            round(f);
            assertEquals(List.of(List.of(theirs), List.of(theirs)), f.sessionsArrived(),
                "again each open round: a sign-in that failed for another reason than its values is tried again (the sign-in skips the rest)");
        }
    }

    @Test
    void renewedValuesReplaceTheOldOnes() throws Exception {
        try (VaultFixture f = open(dir)) {
            f.sessionsHere(x(login("twitter", "1500", "viejo-inventado")));
            round(f);
            Instant first = Present.of(f.vaultSessions().get(X)).at();
            f.sessionsHere(x(login("twitter", "1500", "nuevo-inventado")));
            round(f);
            SharedSession now = Present.of(f.vaultSessions().get(X));
            assertEquals(Map.of("cookie", "nuevo-inventado"), now.fields());
            assertTrue(now.at().isAfter(first), "stored when read: " + now.at() + " after " + first);
        }
    }

    @Test
    void notWorkingValuesNeverReplaceTheLastThatWorked() throws Exception {
        try (VaultFixture f = open(dir)) {
            f.sessionsHere(x(login("twitter", "1500", "funciona-inventado")));
            round(f);
            SharedSession worked = Present.of(f.vaultSessions().get(X));
            f.sessionsHere(x(notWorking("twitter", "1500"))); // signed in, not working (Meta erased its values)
            round(f);
            assertEquals(worked, f.vaultSessions().get(X), "the last that worked stays");
        }
    }

    @Test
    void signingOutHereSendsARemoval() throws Exception {
        try (VaultFixture f = open(dir)) {
            f.sessionsHere(x(login("twitter", "1500", "valor-inventado")));
            round(f);
            f.sessionsHere(Map.of("twitter", List.of())); // read, and the account isn't there
            round(f);
            SharedSession gone = Present.of(f.vaultSessions().get(X));
            assertTrue(gone.gone(), "a removal in the vault");
            assertEquals(Map.of(), gone.fields(), "with no values");
            List<List<SharedSession>> arrived = f.sessionsArrived();
            assertEquals(List.of(), arrived.get(arrived.size() - 1), "and no longer among the live ones");
        }
    }

    @Test
    void aBridgeThatCantBeReadNeverBuriesItsAccounts() throws Exception {
        try (VaultFixture f = open(dir)) {
            f.sessionsHere(x(login("twitter", "1500", "valor-inventado")));
            round(f);
            SharedSession live = Present.of(f.vaultSessions().get(X));
            f.sessionsHere(Map.of("instagram", List.of())); // X's database couldn't be read: left out
            round(f);
            assertEquals(live, f.vaultSessions().get(X), "as it was");
            f.sessionsHere(Map.of());
            round(f);
            assertEquals(live, f.vaultSessions().get(X), "nothing read at all: still as it was");
            f.sessionsHere(x(login("twitter", "1500", "valor-inventado"))); // read again, the same
            round(f);
            assertEquals(live, f.vaultSessions().get(X));
        }
    }

    @Test
    void googleMessagesNeverGoesUpEvenIfReadByMistake() throws Exception {
        try (VaultFixture f = open(dir)) {
            f.sessionsFrom(VaultFixture.OTHER, List.of(new SharedSession("gmessages", "7", T, false, Map.of("pairing", "puesto-inventado"))));
            Map<String, List<SharedSession>> read = new HashMap<>(x(login("twitter", "1500", "valor-inventado")));
            read.put("gmessages", List.of(login("gmessages", "9", "leido-inventado")));
            f.sessionsHere(read);
            round(f); // the account's taken in first; what only this computer has goes up the next round
            round(f);
            assertEquals(Set.of(X), f.vaultSessions().keySet(), "only X");
            for (List<SharedSession> told : f.sessionsArrived()) {
                assertTrue(told.stream().noneMatch(s -> s.bridge().equals("gmessages")), "never handed on: " + told);
            }
        }
    }

    @Test
    void nothingIsSentOrAppliedUnlessOpen() throws Exception {
        for (CloudSync.VaultState state : List.of(CloudSync.VaultState.NONE, CloudSync.VaultState.LOCKED, CloudSync.VaultState.DECLINED,
            CloudSync.VaultState.REMOVED, CloudSync.VaultState.UNRECOGNIZED, CloudSync.VaultState.MISSING)) {
            try (VaultFixture f = new VaultFixture(Files.createDirectories(dir.resolve(state.name())))) {
                f.sessionsHere(x(login("twitter", "1500", "valor-inventado")));
                if (state != CloudSync.VaultState.NONE) {
                    String code = f.otherComputerMadeIt(null);
                    f.sessionsFrom(VaultFixture.OTHER, List.of(new SharedSession("instagram", "42", T, false, Map.of("sessionid", "otro"))));
                    switch (state) {
                        case DECLINED -> f.cloud().vault().declineVault(true).get();
                        case REMOVED -> {
                            f.openHere(code);
                            f.removeHere();
                        }
                        case UNRECOGNIZED -> {
                            f.openHere(code);
                            f.raiseGenerationByHand();
                        }
                        case MISSING -> {
                            f.openHere(code);
                            f.deleteVaultFileByHand();
                        }
                        default -> { }
                    }
                }
                int asked = f.requests().size();
                assertEquals(state, f.cloud().syncNow().get().vault());
                assertTrue(f.requests().subList(asked, f.requests().size()).stream().noneMatch(r -> r.startsWith("PUT ") && r.endsWith("unichat-sessions.json")),
                    state + ": nothing of it sent " + f.requests());
                assertEquals(List.of(), f.sessionsArrived(), state + ": nothing applied");
                assertFalse(Files.exists(f.data().resolve(SessionsPart.FILE)), state + ": nothing kept");
            }
        }
    }

    /** Removed from the vault: what this computer kept of the sessions goes, and the vault it held is still named here. */
    @Test
    void aRoundThatFindsThisComputerRemovedForgetsTheSessionsKeptHere() throws Exception {
        try (VaultFixture f = open(dir)) {
            f.sessionsHere(x(login("twitter", "1500", "valor-inventado")));
            f.sessionsFrom(VaultFixture.OTHER, List.of(new SharedSession("instagram", "42", T, false, Map.of("sessionid", "otro"))));
            round(f);
            Path kept = f.data().resolve(SessionsPart.FILE);
            assertTrue(Files.exists(kept), "kept here while open");
            String held = Settings.get().getString(VaultParts.ID);
            assertNotNull(held);
            Settings.get().set(SharedSession.REFUSED, "{\"twitter/1500\":\"hash\"}"); // a refusal the sign-in kept
            f.removeHere();
            assertEquals(CloudSync.VaultState.REMOVED, f.cloud().syncNow().get().vault());
            assertFalse(Files.exists(kept), "the sessions kept here are gone");
            for (String k : List.of(SessionsPart.HERE, SessionsPart.BURIED, SessionsPart.BASE, SharedSession.REFUSED)) assertNull(Settings.get().getString(k), k);
            assertEquals(held, Settings.get().getString(VaultParts.ID), "the vault's id kept: it may let this computer back in");
        }
    }

    /** An entry signed in since its own {@code at}. */
    private static SessionsPart.Entry e(SharedSession s) {
        return new SessionsPart.Entry(s, s.at());
    }

    @Test
    void mergeTakesTheLaterOfEachKey() {
        SessionsPart.Entry mineX = e(new SharedSession("twitter", "1500", T, false, Map.of("cookie", "mio")));
        SessionsPart.Entry theirsX = e(new SharedSession("twitter", "1500", T.plusSeconds(1), false, Map.of("cookie", "suyo")));
        SessionsPart.Entry mineIg = e(new SharedSession("instagram", "42", T.plusSeconds(5), false, Map.of("sessionid", "mio")));
        SessionsPart.Entry theirsIgGone = e(SharedSession.gone("instagram", "42", T.plusSeconds(4)));
        SessionsPart.Entry onlyMine = e(new SharedSession("discord", "7", T, false, Map.of("token", "mio")));
        SessionsPart.Entry onlyTheirs = e(SharedSession.gone("slack", "T1-U1", T));
        String d = onlyMine.session().key();
        String sl = onlyTheirs.session().key();
        Map<String, SessionsPart.Entry> merged = SessionsPart.merge(Map.of(X, mineX, IG, mineIg, d, onlyMine), Map.of(X, theirsX, IG, theirsIgGone, sl, onlyTheirs));
        SessionsPart.Entry igAfterTheRemoval = new SessionsPart.Entry(mineIg.session(), mineIg.since(), T.plusSeconds(4), List.of());
        assertEquals(Map.of(X, theirsX, IG, igAfterTheRemoval, d, onlyMine, sl, onlyTheirs), merged,
            "the later of each, a sign-in after a removal included (with the removal it outlived)");
        SessionsPart.Entry laterGone = e(SharedSession.gone("instagram", "42", T.plusSeconds(6)));
        assertEquals(laterGone, SessionsPart.merge(Map.of(IG, mineIg), Map.of(IG, laterGone)).get(IG), "a later removal wins over an entry");
        SessionsPart.Entry sameTime = e(SharedSession.gone("twitter", "1500", T));
        assertEquals(sameTime, SessionsPart.merge(Map.of(X, mineX), Map.of(X, sameTime)).get(X), "at the same time, the removal");
        assertEquals(sameTime, SessionsPart.merge(Map.of(X, sameTime), Map.of(X, mineX)).get(X), "whichever side holds it");
    }

    @Test
    void valuesRenewedAfterARemovalNeverOutliveIt() {
        SessionsPart.Entry removed = e(SharedSession.gone("twitter", "1500", T.plusSeconds(10)));
        // Renewed at T+20 on a computer signed in since T that hadn't seen the removal: later, but signed in before it.
        SessionsPart.Entry renewed = new SessionsPart.Entry(new SharedSession("twitter", "1500", T.plusSeconds(20), false,
            Map.of("cookie", "renovado")), T);
        assertEquals(removed, SessionsPart.merge(Map.of(X, removed), Map.of(X, renewed)).get(X), "merging its upload keeps the removal");
        assertEquals(removed, SessionsPart.merge(Map.of(X, renewed), Map.of(X, removed)).get(X), "and so does the computer that renewed");
        SessionsPart.Entry signedInAfter = new SessionsPart.Entry(renewed.session(), T.plusSeconds(15));
        assertEquals(new SessionsPart.Entry(renewed.session(), T.plusSeconds(15), T.plusSeconds(10), List.of()),
            SessionsPart.merge(Map.of(X, removed), Map.of(X, signedInAfter)).get(X), "a sign-in after it wins, the removal kept");
    }

    /**
     * Three computers' entries for one key, two live and a removal, met in every order: each order gives the same entry.
     * Every pick of since/at/values from a small pool, so a cycle (A beats B, B beats C, C beats A) can't hide.
     */
    @Test
    void mergeGivesTheSameWhateverOrderThreeEntriesArriveIn() {
        List<SessionsPart.Entry> lives = new ArrayList<>();
        for (int since : new int[] {0, 10, 20}) {
            for (int renewed : new int[] {0, 15, 100}) {
                for (String value : List.of("uno", "dos")) {
                    lives.add(new SessionsPart.Entry(new SharedSession("twitter", "1500", T.plusSeconds(since + renewed), false,
                        Map.of("cookie", value)), T.plusSeconds(since)));
                }
            }
        }
        List<SessionsPart.Entry> removals = new ArrayList<>();
        for (int at : new int[] {0, 5, 10, 12, 15, 20, 30}) removals.add(e(SharedSession.gone("twitter", "1500", T.plusSeconds(at))));
        for (SessionsPart.Entry a : lives) {
            for (SessionsPart.Entry b : lives) {
                for (SessionsPart.Entry g : removals) sameInEveryOrder(a, b, g);
            }
            for (SessionsPart.Entry g : removals) for (SessionsPart.Entry h : removals) sameInEveryOrder(a, g, h);
        }
    }

    /** Three entries of one key, met in every order and grouped both ways: one result. */
    private static void sameInEveryOrder(SessionsPart.Entry a, SessionsPart.Entry b, SessionsPart.Entry c) {
        List<List<SessionsPart.Entry>> orders = List.of(List.of(a, b, c), List.of(a, c, b), List.of(b, a, c),
            List.of(b, c, a), List.of(c, a, b), List.of(c, b, a));
        SessionsPart.Entry first = folded(orders.get(0));
        for (List<SessionsPart.Entry> order : orders) assertEquals(first, folded(order), () -> "order " + order);
        assertEquals(first, SessionsPart.merge(Map.of(X, a), SessionsPart.merge(Map.of(X, b), Map.of(X, c))).get(X), "grouped the other way");
    }

    /**
     * A sign-in renewed since beats one made later but left to expire: A signed in at 0 and renewed at 100 beats B signed
     * in by hand at 50 and never renewed, so a new computer gets A's working values. A removal at 30 still takes A
     * (signed in before it) and leaves B; one at 60 takes both.
     */
    @Test
    void valuesRenewedLaterBeatAnotherSignInsStaleOnes() {
        SessionsPart.Entry a = new SessionsPart.Entry(new SharedSession("twitter", "1500", T.plusSeconds(100), false, Map.of("cookie", "a")), T);
        SessionsPart.Entry b = new SessionsPart.Entry(new SharedSession("twitter", "1500", T.plusSeconds(50), false, Map.of("cookie", "b")),
            T.plusSeconds(50));
        for (SessionsPart.Entry won : List.of(folded(List.of(a, b)), folded(List.of(b, a)))) {
            assertEquals(Map.of("cookie", "a"), won.session().fields(), "the values renewed last");
        }
        SessionsPart.Entry at30 = e(SharedSession.gone("twitter", "1500", T.plusSeconds(30)));
        assertEquals(Map.of("cookie", "b"), folded(List.of(a, b, at30)).session().fields(), "A signed in before the removal");
        assertEquals(Map.of("cookie", "b"), folded(List.of(a, at30, b)).session().fields());
        assertTrue(folded(List.of(a, b, e(SharedSession.gone("twitter", "1500", T.plusSeconds(60))))).session().gone(), "both before it");
    }

    /** {@code n} sign-ins of one key none of which beats another both ways: each later one renewed less recently. */
    private static SessionsPart.Entry frontier(int n) {
        List<SessionsPart.Entry> all = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            all.add(new SessionsPart.Entry(new SharedSession("twitter", "1500", T.plusSeconds(10_000L - i), false, Map.of("cookie", "v" + i)),
                T.plusSeconds(i)));
        }
        return folded(all);
    }

    /**
     * A key the account says holds more than {@link SessionsPart#MAX_OTHERS} other sign-ins is refused whole (each one
     * read is met with all the others: thousands took minutes, every round): 32 read whole, 33 not at all.
     */
    @Test
    void aKeyHoldingTooManyOtherSignInsIsRefusedWhole() {
        SessionsPart.Entry most = frontier(SessionsPart.MAX_OTHERS + 1);
        assertEquals(SessionsPart.MAX_OTHERS, most.others().size());
        assertEquals(Map.of(X, most), SessionsPart.parsed(SessionsPart.bundleOf(VaultFixture.OTHER, T, Map.of(X, most))), "32: whole");
        SessionsPart.Entry tooMany = frontier(SessionsPart.MAX_OTHERS + 2);
        assertEquals(Map.of(), SessionsPart.parsed(SessionsPart.bundleOf(VaultFixture.OTHER, T, Map.of(X, tooMany))), "33: none of it");
    }

    /** What a key holds (the removal seen, the other sign-ins kept) goes to the account and comes back as it was. */
    @Test
    void whatAKeyHoldsTravelsWhole() {
        SessionsPart.Entry a = new SessionsPart.Entry(new SharedSession("twitter", "1500", T.plusSeconds(100), false, Map.of("cookie", "a")), T);
        SessionsPart.Entry b = new SessionsPart.Entry(new SharedSession("twitter", "1500", T.plusSeconds(50), false, Map.of("cookie", "b")),
            T.plusSeconds(50));
        SessionsPart.Entry held = folded(List.of(e(SharedSession.gone("twitter", "1500", T.minusSeconds(5))), a, b));
        Map<String, SessionsPart.Entry> sent = Map.of(X, held);
        assertEquals(sent, SessionsPart.parsed(SessionsPart.bundleOf(VaultFixture.OTHER, T, sent)));
    }

    /** The entries merged one after another, as computers meet them. */
    private static SessionsPart.Entry folded(List<SessionsPart.Entry> order) {
        Map<String, SessionsPart.Entry> out = Map.of(X, order.get(0));
        for (SessionsPart.Entry e : order.subList(1, order.size())) out = SessionsPart.merge(out, Map.of(X, e));
        return Present.of(out.get(X));
    }

    /** One computer's part driven by hand over a vault, at the times given. */
    private static final class Here implements AutoCloseable {
        final FakeDav dav = new FakeDav("u", "p");
        final Map<String, String> were = new HashMap<>();
        final AtomicReference<Map<String, List<SharedSession>>> read = new AtomicReference<>(Map.of());
        final List<List<SharedSession>> arrived = new ArrayList<>();
        final SessionsPart part;
        final Vault.Created vault;

        Here(Path dir) throws IOException, Vault.Exists {
            for (String k : List.of(SessionsPart.HERE, SessionsPart.BURIED, SessionsPart.BASE, "cloud.machine")) {
                were.put(k, Settings.get().getString(k));
                Settings.get().set(k, null);
            }
            Settings.get().set("cloud.machine", VaultFixture.HERE);
            vault = Vault.create(plain(), VaultFixture.HERE, "Escritorio");
            part = new SessionsPart(dir.resolve(SessionsPart.FILE), read::get, (live, own) -> arrived.add(live));
        }

        Storage plain() {
            return new WebDav(dav.url(), "u", "p");
        }

        Storage sealed() {
            return new SealedStorage(plain(), () -> vault.vk().clone());
        }

        void round(Instant now, Map<String, List<SharedSession>> bridges) throws IOException {
            read.set(bridges);
            part.part().sync(sealed(), now);
            part.roundDone();
        }

        Map<String, SharedSession> inVault() throws IOException {
            return SessionsPart.entries(Present.of(Bundle.parse(sealed().get(PLAIN))));
        }

        /** Another computer's part, as it sends it. */
        void theirs(Instant at, SharedSession... entries) throws IOException {
            sealed().put(PLAIN, SessionsPart.bundle(VaultFixture.OTHER, at, List.of(entries)).toBytes());
        }

        @Override
        public void close() {
            dav.close();
            were.forEach(Settings.get()::set);
        }
    }

    @Test
    void aRemovalOnOneComputerIsNeverUndoneByAnotherStillSignedIn() throws Exception {
        try (Here here = new Here(dir)) {
            here.round(T, x(login("twitter", "1500", "viejo-inventado")));
            assertFalse(Present.of(here.inVault().get(X)).gone());
            SharedSession removed = SharedSession.gone("twitter", "1500", T.plusSeconds(10)); // signed out on the other computer
            here.theirs(T.plusSeconds(10), removed);

            here.round(T.plusSeconds(20), x(login("twitter", "1500", "viejo-inventado"))); // still signed in here
            assertEquals(removed, here.inVault().get(X), "the vault keeps the removal");
            assertTrue(here.arrived.get(here.arrived.size() - 1).isEmpty(), "and it's no longer handed on as live");

            here.round(T.plusSeconds(30), x(login("twitter", "1500", "renovado-inventado"))); // Meta renews the cookies
            assertEquals(removed, here.inVault().get(X), "renewed here: still removed");

            here.round(T.plusSeconds(40), Map.of("twitter", List.of())); // signed out here too
            assertEquals(removed, here.inVault().get(X));

            here.round(T.plusSeconds(50), x(login("twitter", "1500", "otra-vez-inventado"))); // signed in again here
            SharedSession back = Present.of(here.inVault().get(X));
            assertFalse(back.gone(), "a new sign-in is live again");
            assertEquals(T.plusSeconds(50), back.at(), "after the removal");
            assertEquals(Map.of("cookie", "otra-vez-inventado"), back.fields());
        }
    }

    @Test
    void aNewSignInAfterARemovalWins() throws Exception {
        try (Here here = new Here(dir)) {
            here.round(T, x(login("twitter", "1500", "valor-inventado")));
            here.round(T.plusSeconds(10), Map.of("twitter", List.of()));
            assertEquals(SharedSession.gone("twitter", "1500", T.plusSeconds(10)), here.inVault().get(X), "removed here at t1");
            here.round(T.plusSeconds(20), x(login("twitter", "1500", "valor-inventado"))); // the same account, signed in again
            SharedSession back = Present.of(here.inVault().get(X));
            assertFalse(back.gone());
            assertEquals(T.plusSeconds(20), back.at(), "live at t2");
            assertNotNull(here.arrived.get(here.arrived.size() - 1).stream().filter(s -> s.key().equals(X)).findFirst().orElse(null), "handed on");
        }
    }

    @Test
    void aRenewalBeforeTheRemovalWasSeenNeverUndoesIt() throws Exception {
        try (Here here = new Here(dir)) {
            here.round(T, x(login("twitter", "1500", "viejo-inventado")));
            SharedSession removed = SharedSession.gone("twitter", "1500", T.plusSeconds(10)); // signed out on the other computer
            here.theirs(T.plusSeconds(10), removed);
            // Meta renewed the cookies here before this computer saw the removal: its entry is later, its sign-in isn't.
            here.round(T.plusSeconds(20), x(login("twitter", "1500", "renovado-inventado")));
            assertEquals(removed, here.inVault().get(X), "the removal stays");
            here.round(T.plusSeconds(30), x(login("twitter", "1500", "renovado-inventado")));
            assertEquals(removed, here.inVault().get(X), "and the round after");
            assertTrue(here.arrived.get(here.arrived.size() - 1).isEmpty(), "never handed on as live");
        }
    }

    @Test
    void anEntryAddedElsewhereIsNeverLostToThisComputersChange() throws Exception {
        try (Here here = new Here(dir)) {
            here.round(T, x(login("twitter", "1500", "viejo-inventado")));
            SharedSession ig = new SharedSession("instagram", "42", T.plusSeconds(10), false, Map.of("sessionid", "suyo-inventado"));
            here.theirs(T.plusSeconds(10), Present.of(here.inVault().get(X)), ig); // the other computer added its own
            here.round(T.plusSeconds(20), x(login("twitter", "1500", "nuevo-inventado"))); // and this one renewed X, later
            assertEquals(ig, here.inVault().get(IG), "the account's is merged, never written over");
            here.round(T.plusSeconds(30), x(login("twitter", "1500", "nuevo-inventado")));
            assertEquals(ig, here.inVault().get(IG));
            assertEquals(Map.of("cookie", "nuevo-inventado"), Present.of(here.inVault().get(X)).fields(), "and this computer's change goes up after");
        }
    }

    @Test
    void aComputerSignedInWithTheVaultsValuesIsSignedInAsLongAsThey() throws Exception {
        try (Here here = new Here(dir)) {
            here.theirs(T, new SharedSession("twitter", "1500", T, false, Map.of("cookie", "de-la-boveda"))); // signed in elsewhere at T
            here.round(T.plusSeconds(20), x(login("twitter", "1500", "de-la-boveda"))); // signed in here with those values
            SharedSession removed = SharedSession.gone("twitter", "1500", T.plusSeconds(15)); // removed there before this was seen
            here.theirs(T.plusSeconds(15), removed);
            here.round(T.plusSeconds(30), x(login("twitter", "1500", "de-la-boveda")));
            here.round(T.plusSeconds(40), x(login("twitter", "1500", "de-la-boveda")));
            assertEquals(removed, here.inVault().get(X), "its sign-in is the vault's, from before the removal");
            here.round(T.plusSeconds(50), x(login("twitter", "1500", "renovado-inventado"))); // renewed here later
            assertEquals(removed, here.inVault().get(X), "and stays so through renewals");
        }
    }

    /** The vault's entry with this computer's values, read later elsewhere, wins: this computer's earlier sign-in is kept. */
    @Test
    void theVaultsLaterReadOfTheSameValuesKeepsThisComputersEarlierSignIn() throws Exception {
        try (Here here = new Here(dir)) {
            here.round(T, x(login("twitter", "1500", "las-mismas"))); // signed in here since T
            here.theirs(T.plusSeconds(10), new SharedSession("twitter", "1500", T.plusSeconds(10), false, Map.of("cookie", "las-mismas")));
            here.round(T.plusSeconds(20), x(login("twitter", "1500", "las-mismas")));
            SharedSession removed = SharedSession.gone("twitter", "1500", T.plusSeconds(5)); // after T, before the other's read
            here.theirs(T.plusSeconds(5), removed);
            here.round(T.plusSeconds(30), x(login("twitter", "1500", "las-mismas")));
            here.round(T.plusSeconds(40), x(login("twitter", "1500", "las-mismas")));
            assertEquals(removed, here.inVault().get(X), "the same sign-in, since T: removed, the round after too");
        }
    }

    @Test
    void aSignInWithTheVaultsValuesStaysAsOldThroughARenewal() throws Exception {
        try (Here here = new Here(dir)) {
            here.theirs(T, new SharedSession("twitter", "1500", T, false, Map.of("cookie", "de-la-boveda"))); // signed in elsewhere at T
            here.round(T.plusSeconds(20), x(login("twitter", "1500", "de-la-boveda"))); // signed in here with those values
            here.round(T.plusSeconds(30), x(login("twitter", "1500", "renovado-inventado"))); // then renewed here
            SharedSession removed = SharedSession.gone("twitter", "1500", T.plusSeconds(15)); // removed there before either was seen
            here.theirs(T.plusSeconds(15), removed);
            here.round(T.plusSeconds(40), x(login("twitter", "1500", "renovado-inventado")));
            here.round(T.plusSeconds(50), x(login("twitter", "1500", "renovado-inventado")));
            assertEquals(removed, here.inVault().get(X), "renewed values of a sign-in from before the removal never outlive it");
        }
    }
}
