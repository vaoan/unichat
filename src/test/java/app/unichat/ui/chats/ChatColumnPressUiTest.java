package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.api.WindowState;
import app.unichat.service.ChatChanges;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.Waits;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The list's filters, a server's channels and the side panel's tabs, pressed as a person does. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ChatColumnPressUiTest {
    static final String SERVER = "!server:demo";
    private static final List<String> CHANNELS = List.of("!srv-general:demo", "!srv-memes:demo");

    private @Nullable PersonWindow w;

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow open(MockChatService svc) throws InterruptedException {
        w = PersonWindow.open(svc, PersonWindow.FAMILY);
        return w;
    }

    private static Node filter(PersonWindow pw, String label) throws InterruptedException {
        return pw.find("the filter " + label, n -> n.getStyleClass().contains("filter-part") && n instanceof ToggleButton t
                && (label.equals(t.getText()) || (t.getTooltip() != null && label.equals(t.getTooltip().getText()))));
    }

    @Test
    @Covers("chats/FilterBar.java:build.part")
    void eachFilterPressedShowsItsList() throws Exception {
        PersonWindow pw = open(new MockChatService());
        Node unread = filter(pw, I18n.t("chatList.chip.unread"));
        Person.accessible(unread);
        pw.person.press(unread);
        FxWait.until("the unread show", () -> ChatsPress.place(pw).view() == WindowState.View.UNREAD);
        pw.person.press(filter(pw, I18n.t("chatList.chip.lowPriority")));
        FxWait.until("the low priority show", () -> ChatsPress.place(pw).view() == WindowState.View.LOW_PRIORITY);
        pw.person.press(filter(pw, I18n.t("chatList.chip.favorites")));
        FxWait.until("the favorites show", () -> ChatsPress.place(pw).view() == WindowState.View.FAVORITES);
        Node all = filter(pw, I18n.t("chatList.chip.all"));
        pw.person.press(all);
        FxWait.until("all of them", () -> ChatsPress.place(pw).view() == WindowState.View.INBOX);
        Person.reachable(all); // the chosen part is the bar's one Tab stop
    }

    @Test
    @Covers({"chats/SpaceChannelsView.java:spaceChannels.markAllRead", "chats/SpaceChannelsView.java:SpaceChannelsView.spaceChannels.back"})
    void aServersChannelsAreAllReadWithItsHeaderAndBackLeavesIt() throws Exception {
        MockChatService svc = new MockChatService();
        for (String ch : CHANNELS) ChatChanges.change(svc, ch, c -> c.setUnreadCount(2));
        PersonWindow pw = open(svc);
        pw.person.press(ChatsPress.row(pw, ".chat-list", SERVER));
        FxWait.until("its channels show", () -> SERVER.equals(ChatsPress.place(pw).spaceId()));
        Node mark = pw.control(I18n.t("spaceChannels.markAllRead"));
        Person.reachable(mark);
        pw.person.press(mark);
        FxWait.until("every channel read", () -> CHANNELS.stream().noneMatch(ch -> Present.of(svc.chat(ch)).isUnread()));
        FxWait.until("nothing left to read", mark::isDisabled);
        Node back = pw.control(I18n.t("spaceChannels.back"));
        Person.reachable(back);
        pw.person.press(back);
        FxWait.until("out of the server", () -> ChatsPress.place(pw).spaceId() == null);
    }

    @Test
    @Covers("chats/SidePanel.java:SidePanel.b")
    void theSidePanelsTabsShowWhatTheySay() throws Exception {
        PersonWindow pw = open(new MockChatService());
        FxWait.onFx(() -> pw.view.showPanel(SidePanel.Tab.PROFILE)); // opened by the chat's header (its own test)
        SidePanel panel = (SidePanel) pw.find(".side-panel");
        for (SidePanel.Tab t : List.of(SidePanel.Tab.STICKERS, SidePanel.Tab.GIFS, SidePanel.Tab.FAVORITES, SidePanel.Tab.EMOJIS, SidePanel.Tab.PROFILE)) {
            Node tab = pw.find("the tab " + t, n -> n instanceof ToggleButton b && ChatsPress.inside(n, "side-panel-tabs") && t.label().equals(b.getText()));
            Person.reachable(tab);
            java.util.List<String> heard = Waits.mouseHeard();
            pw.person.press(tab);
            Waits.until(t + " shows", () -> panel.current() == t && ((ToggleButton) tab).isSelected(), () -> "showing " + panel.current()
                    + ", tab selected " + ((ToggleButton) tab).isSelected() + " at " + tab.localToScreen(tab.getBoundsInLocal()) + ", heard " + heard);
        }
        assertTrue(FxWait.fx(() -> pw.view.lookupAll("*").stream().anyMatch(n -> n instanceof InfoPane i && i.isVisible() && i.getScene() != null)),
                "the profile is the chat's info");
    }
}
