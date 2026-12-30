package app.unichat.service.pages;

import app.unichat.bridge.SessionFields;
import app.unichat.api.Computer;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.pages.MissingHere.Item;
import app.unichat.service.pages.MissingHere.Kind;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState.Sheet;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What another computer has and this one doesn't, each with what to do about it. */
class MissingHereTest {
    private static final Instant SEEN = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant NOW = SEEN.plusSeconds(3 * 3600);
    private static final Computer.Signed WHATSAPP = new Computer.Signed("whatsapp", "Personal", true);

    private static Computer computer(String name, Instant seen, Computer.Signed... signed) {
        return new Computer("m-" + name, name, seen, List.of(signed));
    }

    private static Account here(Network n, String label, AccountStatus status) {
        return new Account(n.protocolId() + ":" + label, n, label, status, null);
    }

    @Test
    void aDeviceNetworkOnAnotherComputerIsToLinkHere() {
        List<Item> items = MissingHere.of(List.of(computer("Escritorio", SEEN, WHATSAPP)), List.of(), List.of());
        assertEquals(List.of(new Item(Network.WHATSAPP, "Personal", Kind.LINK_HERE, null, null)), items);
    }

    @Test
    void telegramBeingLetInFromAnotherComputerIsNotToLinkHereWhileItsLineShows() {
        Computer.Signed telegram = new Computer.Signed("telegram", "@ana", true);
        List<Computer> others = List.of(computer("Escritorio", SEEN, telegram));
        SignInOutcome asking = new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.SIGNING_IN, null, null, "Escritorio");
        assertEquals(List.of(), MissingHere.of(others, List.of(), List.of(asking)), "the sign-in's line says it");
        SignInOutcome failed = new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.FAILED, "x", null, "Escritorio");
        assertEquals(List.of(), MissingHere.of(others, List.of(), List.of(failed)), "its line offers signing in again");
        assertEquals(List.of(new Item(Network.TELEGRAM, "@ana", Kind.LINK_HERE, null, null)), MissingHere.of(others, List.of(), List.of()),
                "no line (an ask that ended quietly): linked here by hand");
        SignInOutcome vaults = new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.FAILED, "x");
        assertEquals(1, MissingHere.of(others, List.of(), List.of(vaults)).size(), "a device network's line not from another computer is none of this");
    }

    @Test
    void whatsAlsoHereIsNotListed() {
        List<Computer> others = List.of(computer("Escritorio", SEEN, WHATSAPP, new Computer.Signed("signal", "+57 300", true)));
        List<Item> items = MissingHere.of(others,
                List.of(here(Network.WHATSAPP, "Personal", AccountStatus.CONNECTED), here(Network.SIGNAL, "+57 311", AccountStatus.CONNECTED)), List.of());
        assertEquals(List.of(new Item(Network.SIGNAL, "+57 300", Kind.LINK_HERE, null, null)), items,
                "matched by network and label: another Signal number here is not that one");
    }

    @Test
    void googleMessagesElsewhereSaysWhereAndWhen() {
        Computer.Signed working = new Computer.Signed("gmessages", "+57 300", true);
        Computer laptop = computer("Portátil", SEEN, working);
        assertEquals(List.of(new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.GOOGLE_MESSAGES_ELSEWHERE, "Portátil", SEEN)),
                MissingHere.of(List.of(laptop), List.of(), List.of()));
        assertEquals(List.of(), MissingHere.of(List.of(laptop), List.of(here(Network.GOOGLE_MESSAGES, "+57 300", AccountStatus.CONNECTED)), List.of()), "working here: nothing");
        Computer notWorking = computer("Portátil", SEEN, new Computer.Signed("gmessages", "+57 300", false));
        assertEquals(List.of(new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.LINK_HERE, null, null)),
                MissingHere.of(List.of(notWorking), List.of(), List.of()));
    }

    @Test
    void twoComputersWithTheSameNetworkListItOnce() {
        Instant later = SEEN.plusSeconds(3600);
        Computer.Signed gm = new Computer.Signed("gmessages", "+57 300", true);
        List<Computer> others = List.of(computer("Escritorio", SEEN, WHATSAPP, new Computer.Signed("gmessages", "+57 300", false)),
                computer("Portátil", later, WHATSAPP, gm));
        assertEquals(List.of(new Item(Network.WHATSAPP, "Personal", Kind.LINK_HERE, null, null),
                new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.GOOGLE_MESSAGES_ELSEWHERE, "Portátil", later)),
                MissingHere.of(others, List.of(), List.of()), "the computer seen last says where it is");
    }

    @Test
    void aNetworkThatIsntOursIsSkipped() {
        assertEquals(List.of(), MissingHere.of(List.of(computer("Escritorio", SEEN, new Computer.Signed("icq", "x", true),
                new Computer.Signed("matrix", "@a:b", true))), List.of(), List.of()));
    }

    @Test
    void theLatestSeenComputerSaysWhereGoogleMessagesIs() {
        Instant later = SEEN.plusSeconds(3600);
        List<Computer> others = List.of(computer("Escritorio", SEEN, new Computer.Signed("gmessages", "+57 300", true)),
                computer("Portátil", later, new Computer.Signed("gmessages", "+57 300", false)));
        assertEquals(List.of(new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.LINK_HERE, null, null)),
                MissingHere.of(others, List.of(), List.of()), "stopped where it was seen last: an older file saying it works is out of date");
    }

    @Test
    void googleMessagesHereInAnyStateButWaitingForLoginIsHere() {
        Computer laptop = computer("Portátil", SEEN, new Computer.Signed("gmessages", "+57 300", true));
        assertEquals(List.of(), MissingHere.of(List.of(laptop), List.of(here(Network.GOOGLE_MESSAGES, "+57 300", AccountStatus.ERROR)), List.of()), "here, with an error: its own row says so");
        assertEquals(List.of(new Item(Network.GOOGLE_MESSAGES, "+57 300", Kind.GOOGLE_MESSAGES_ELSEWHERE, "Portátil", SEEN)),
                MissingHere.of(List.of(laptop), List.of(here(Network.GOOGLE_MESSAGES, "+57 300", AccountStatus.NEEDS_LOGIN)), List.of()));
    }

    @Test
    void aCookieNetworkTheVaultSignsInIsNotListed() {
        List<Computer.Signed> shared = SessionFields.BRIDGES.stream().map(b -> new Computer.Signed(b, "ana", true)).toList();
        List<SignInOutcome> tried = SessionFields.BRIDGES.stream().map(Network::fromProtocolId).filter(java.util.Objects::nonNull)
                .map(n -> new SignInOutcome(n, "1", SignInOutcome.State.FAILED, null)).toList();
        assertEquals(List.of(), MissingHere.of(List.of(new Computer("m", "Escritorio", SEEN, shared)), List.of(), tried),
                "signed in by itself from the vault: how it goes is in the sign-in lines above the accounts");
    }

    @Test
    void aCookieNetworkNothingSignsInHereIsToLinkHere() {
        Computer.Signed ig = new Computer.Signed("instagram", "ana", true);
        Computer.Signed slack = new Computer.Signed("slack", "Equipo", true);
        List<SignInOutcome> tried = List.of(new SignInOutcome(Network.SLACK, "T1", SignInOutcome.State.SIGNED_IN, null, "Equipo"));
        assertEquals(List.of(new Item(Network.INSTAGRAM, "ana", Kind.LINK_HERE, null, null)),
                MissingHere.of(List.of(computer("Escritorio", SEEN, ig, slack)), List.of(), tried),
                "no sign-in from the vault for it (refused on an earlier launch, or the vault doesn't carry it): the person's way in");
    }

    /** Ajustes → Cuentas of {@code svc}, with the other computers {@code others}, seen from {@link #NOW}. */
    private static Context accounts(app.unichat.service.AccountsDemo svc, Computer... others) {
        app.unichat.service.FakeCloud cloud = new app.unichat.service.FakeCloud();
        cloud.computers = List.of(others);
        Context any = Contexts.of(svc, new app.unichat.service.FakeSession(cloud), () -> { });
        return new Context(svc, any.window(), any.place(), any.toast(), any.session(), any.later(),
                java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC), any.steps(), any.changed(), true);
    }

    @Test
    void theAccountsPageListsItUnderTheAccountsWithItsWayIn() throws Exception {
        app.unichat.service.AccountsDemo svc = new app.unichat.service.AccountsDemo(here(Network.TELEGRAM, "+57 300", AccountStatus.CONNECTED));
        try {
            Context c = accounts(svc, computer("Escritorio", SEEN, WHATSAPP));
            AccountsPage page = new AccountsPage();
            Drawn d = page.draw(c);
            List<String> ids = d.page().groups().stream().flatMap(g -> g.items().stream()).map(app.unichat.api.SettingsPages.Item::id).toList();
            assertTrue(ids.indexOf("missing.0") > ids.indexOf("account.telegram:+57 300.status"), "under the accounts: " + ids);
            assertEquals("WhatsApp · Personal", d.item("missing.0").label());
            assertEquals(app.unichat.service.SignInTexts.method(Network.WHATSAPP), d.item("missing.0").help());
            assertEquals(I18n.t("missingHere.linkHereA11y", "WhatsApp", "Personal"), d.item("missing.0.link").a11y());
            var _ = d.press("missing.0.link", "").get();
            assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.WHATSAPP, SignIns.PAGE), c.place().place().sheet(), "that network's sign-in, as by hand");
            assertTrue(page.followsCloud(), "a round may bring another computer's file: the page follows the cloud");
        } finally {
            svc.stop();
        }
    }

    @Test
    void nothingMissingShowsNoGroup() {
        app.unichat.service.AccountsDemo svc = new app.unichat.service.AccountsDemo();
        try {
            assertFalse(new AccountsPage().draw(accounts(svc)).page().groups().stream().anyMatch(g -> g.title().equals(I18n.t("missingHere.title"))));
        } finally {
            svc.stop();
        }
    }

    @Test
    void bringingGoogleMessagesHereWarnsFirstAndSaysWhenItWasSeen() throws Exception {
        app.unichat.service.AccountsDemo svc = new app.unichat.service.AccountsDemo();
        try {
            Context c = accounts(svc, computer("Portátil", SEEN, new Computer.Signed("gmessages", "+57 300", true)));
            AccountsPage page = new AccountsPage();
            Drawn d = page.draw(c);
            assertEquals(I18n.t("missingHere.elsewhere", "Portátil", app.unichat.support.Formats.ago(SEEN, NOW)), d.item("missing.0").help(),
                    "where, and when that computer was seen, in words");
            var _ = d.press("missing.0.bring", "").get();
            Drawn asked = app.unichat.Present.of(c.steps().step(page.id())).draw(c);
            String warns = I18n.t("missingHere.bringWarning", "Portátil");
            assertEquals(warns, asked.item("missing.warning").label());
            assertEquals(Tone.WARNING, asked.item("missing.warning").tone());
            assertEquals(warns + " " + I18n.t("common.cancel"), asked.item("missing.cancel").a11y(), "a screen reader hears the warning first");
            assertEquals(Tone.DANGER, asked.item("missing.bring").tone());
            List<String> order = asked.page().groups().stream().flatMap(g -> g.items().stream()).map(app.unichat.api.SettingsPages.Item::id).toList();
            assertTrue(order.indexOf("missing.cancel") < order.indexOf("missing.bring"), "Cancelar first: " + order);
            var _ = asked.press("missing.cancel", "").get();
            assertNull(c.steps().step(page.id()), "cancelled: the page again");
            assertEquals(Sheet.Kind.NONE, c.place().place().sheet().kind(), "and no sign-in");
            var _ = page.draw(c).press("missing.0.bring", "").get();
            var _ = app.unichat.Present.of(c.steps().step(page.id())).draw(c).press("missing.bring", "").get();
            assertNull(c.steps().step(page.id()));
            assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.GOOGLE_MESSAGES, SignIns.PAGE), c.place().place().sheet());
        } finally {
            svc.stop();
        }
    }
}
