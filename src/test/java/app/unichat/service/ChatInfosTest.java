package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.ChatList.Action;
import app.unichat.api.ChatList.Info;
import app.unichat.api.MenuItem.Check;
import app.unichat.api.SettingsPages;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chat's panel as the core gives it to every window: its words, its actions (the menu's, done by act) and its members. */
class ChatInfosTest {
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    private static final Instant NOW = ZonedDateTime.of(2026, 12, 22, 15, 0, 0, 0, MADRID).toInstant();

    private final ListedService svc = new ListedService();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.fixed(NOW, MADRID));
    private final WindowState place = states.of("w");
    private final ChatList list = views.list("w");

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Chat direct(String id) {
        Chat c = chat(id, Network.TELEGRAM, "Ana", NOW.minusSeconds(60));
        c.setPrefKey("telegram:" + id);
        return c;
    }

    private static List<String> labels(Info info) {
        return info.actions().stream().map(a -> a.icon() + " " + a.item().id() + " " + a.item().label() + " " + a.item().check()).toList();
    }

    @Test
    void theActionsAreTheMenusOwnWordedForThePanelAndTickedWhileOn() {
        Chat c = direct("!d");
        svc.put(c);
        assertEquals(List.of(
                "mute mute " + I18n.t("info.mute") + " OFF",
                "favorite favorite " + I18n.t("info.favorite") + " OFF",
                "pin pin " + I18n.t("info.pin") + " OFF",
                "archive archive " + I18n.t("info.archive") + " OFF",
                "lowPriority lowPriority " + I18n.t("info.toLowPriority") + " OFF",
                "options options " + I18n.t("thread.chatOptions") + " OFF"), labels(list.info("!d")));
        c.setMuted(true);
        c.setFavorite(true);
        c.setArchived(true);
        c.setLowPriority(true);
        List<Action> on = list.info("!d").actions();
        assertEquals(List.of("unmute", "unfavorite", "pin", "unarchive", "toInbox", "options"), on.stream().map(a -> a.item().id()).toList(),
                "each does what the menu's item of that id does");
        assertEquals(I18n.t("info.activated", I18n.t("info.unmute")), on.getFirst().item().label());
        assertEquals(I18n.t("info.activated", I18n.t("info.archived")), on.get(3).item().label());
        assertEquals(I18n.t("info.activated", I18n.t("info.toInbox")), on.get(4).item().label());
        assertEquals(Check.ON, on.getFirst().item().check());
    }

    @Test
    void eachActionIsDoneByActAsTheMenusIs() throws Exception {
        Chat c = direct("!d");
        svc.put(c);
        list.act("!d", list.info("!d").actions().getFirst().item().id(), "").get();
        assertTrue(c.muted(), "muted");
        list.act("!d", list.info("!d").actions().getFirst().item().id(), "").get();
        org.junit.jupiter.api.Assertions.assertFalse(c.muted(), "and back");
    }

    @Test
    void theOptionsActionPutsTheOpenChatsOptionsOverTheWindow() throws Exception {
        svc.put(direct("!d"), direct("!e"));
        place.open("!d");
        list.act("!d", ChatList.OPTIONS, "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, SettingsPages.CHAT), place.place().sheet());
        place.closeSheet();
        ExecutionException refused = assertThrows(ExecutionException.class, () -> list.act("!e", ChatList.OPTIONS, "").get(),
                "the panel is the open chat's: another one's options are no longer offered");
        assertEquals(I18n.t("menu.gone"), app.unichat.Present.of(refused.getCause()).getMessage());
        assertEquals(Sheet.NONE, place.place().sheet());
    }

    @Test
    void aServerHasNoOptionsAmongItsActions() {
        Chat s = chat("!s", Network.DISCORD, "Server", NOW);
        s.setSpace(true);
        s.setPrefKey("discord:!s");
        svc.put(s);
        assertTrue(list.info("!s").actions().stream().noneMatch(a -> a.icon().equals(ChatList.OPTIONS)), labels(list.info("!s")).toString());
    }

    @Test
    void theSubtitleAndTheReminderAreTheCoresWords() {
        Chat c = direct("!d");
        Instant at = NOW.plusSeconds(3600);
        c.setReminderAt(at);
        svc.put(c);
        Info info = list.info("!d");
        assertEquals(Network.TELEGRAM.displayName() + I18n.t("info.direct"), info.subtitle());
        assertEquals(I18n.t("info.reminder", Formats.listStamp(at, NOW, MADRID), Formats.time(at, MADRID)), info.reminder());
        c.setReminderAt(null);
        assertEquals("", list.info("!d").reminder());
    }

    @Test
    void membersAreListedForAGroupCappedAndOneselfIsSaidAsSuch() {
        Chat g = chat("!g", Network.TELEGRAM, "Familia", NOW);
        g.setGroup(true);
        g.setPrefKey("telegram:!g");
        List<Member> many = new ArrayList<>();
        many.add(new Member(svc.myUserId(), "Yo", null));
        for (int i = 0; i < 150; i++) many.add(new Member("@m" + i + ":x", "M" + i, null));
        g.setMembers(many);
        Chat d = direct("!d");
        d.setMembers(List.of(new Member(svc.myUserId(), "Yo", null), new Member("@ana:x", "Ana", null)));
        svc.put(g, d);
        Info info = list.info("!g");
        assertEquals(Network.TELEGRAM.displayName() + I18n.t("info.group"), info.subtitle());
        assertEquals(I18n.t("info.members", 151), info.membersTitle(), "the count is of everyone");
        assertEquals(ChatInfos.MEMBERS_MAX, info.members().size(), "the list is capped");
        assertEquals(I18n.t("info.you", "Yo"), info.members().getFirst().shown());
        assertEquals("Yo", info.members().getFirst().name(), "the picture's initials from the name");
        assertEquals("M0", info.members().get(1).shown());
        Info two = list.info("!d");
        assertEquals("", two.membersTitle(), "a direct chat of two lists nobody");
        assertTrue(two.members().isEmpty());
    }

    @Test
    void aChatTheSessionDoesntHaveHasAnEmptyPanel() {
        assertEquals(new Info("", "", List.of(), "", List.of()), list.info("!gone"));
    }
}
