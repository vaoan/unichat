package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.Commands;
import app.unichat.api.Core;
import app.unichat.api.KeyAction;
import app.unichat.api.MenuItem;
import app.unichat.api.Preferences;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.Sheet;
import app.unichat.api.WindowState.View;
import app.unichat.model.Chat;
import app.unichat.support.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** One window's {@link Commands}: the command bar's offers and what an action does on the core's side. */
final class WindowCommands implements Commands {
    /** The chats offered with nothing typed, and at most. */
    static final int FIRST_CHATS = 6;
    static final int MOST_CHATS = 30;
    /** How much one key makes the text bigger or smaller. */
    static final double ZOOM_STEP = 0.1;
    /** The commands, in the bar's order, with their labels. */
    private static final List<Map.Entry<KeyAction, String>> COMMANDS = List.of(
            Map.entry(KeyAction.VIEW_INBOX, "main.cmd.inbox"), Map.entry(KeyAction.VIEW_UNREAD, "main.cmd.unread"),
            Map.entry(KeyAction.VIEW_FAVORITES, "main.cmd.favorites"), Map.entry(KeyAction.VIEW_LOW_PRIORITY, "main.cmd.lowPriority"),
            Map.entry(KeyAction.VIEW_ARCHIVED, "main.cmd.archived"), Map.entry(KeyAction.FOLDERS, "main.cmd.folders"),
            Map.entry(KeyAction.NEW_CHAT, "main.cmd.newChat"), Map.entry(KeyAction.ACCOUNTS, "main.cmd.accounts"),
            Map.entry(KeyAction.ADD_ACCOUNT, "main.cmd.addAccount"), Map.entry(KeyAction.SETTINGS, "main.cmd.settings"),
            Map.entry(KeyAction.LOG_OUT, "main.cmd.logout"));

    private final WindowViews views;
    private final String window;

    WindowCommands(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    private Place place() { return views.place(window).place(); }

    @Override
    public List<Offer> find(String query) {
        String q = ChatFilter.normalize(query);
        List<Offer> out = new ArrayList<>();
        List<Chat> chats = ChatFilter.writable(views.service().chats(), query, true);
        for (Chat c : chats.subList(0, Math.min(chats.size(), q.isEmpty() ? FIRST_CHATS : MOST_CHATS))) {
            String network = c.network().displayName();
            out.add(new Offer("chat:" + c.id(), c.title(), c.archived() ? I18n.t("commandBar.archivedIn", network) : network,
                    c.id(), KeyAction.NONE));
        }
        List<Offer> commands = new ArrayList<>();
        for (var c : COMMANDS) commands.add(command(c.getKey(), I18n.t(c.getValue())));
        MenuItem older = views.older(window).offer(place().network());
        if (older != null && older.enabled()) commands.add(command(KeyAction.LOAD_OLDER, older.label()));
        for (Offer c : commands) if (q.isEmpty() || ChatFilter.normalize(c.label()).contains(q)) out.add(c);
        return out;
    }

    private static Offer command(KeyAction a, String label) {
        return new Offer("command:" + a.name(), label, Core.keys().keysOf(a), null, a);
    }

    @Override
    public boolean run(KeyAction action) {
        switch (action) {
            case VIEW_INBOX -> go(View.INBOX);
            case VIEW_UNREAD -> go(View.UNREAD);
            case VIEW_FAVORITES -> go(View.FAVORITES);
            case VIEW_LOW_PRIORITY -> go(View.LOW_PRIORITY);
            case VIEW_ARCHIVED -> go(View.ARCHIVED);
            case NEW_CHAT -> views.list(window).choose("newChat");
            case LOAD_OLDER -> views.place(window).showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, place().network(), ""));
            case ZOOM_IN -> zoom(ZOOM_STEP);
            case ZOOM_OUT -> zoom(-ZOOM_STEP);
            case ZOOM_RESET -> zoom(0);
            case ARCHIVE, TOGGLE_READ -> {
                return openChat(action);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    private void go(View v) {
        views.list(window).choose(ChatList.GO_PREFIX + v.name());
    }

    /** The text's size, {@code delta} 0 back to 100 %, said as it now is. */
    private void zoom(double delta) {
        Preferences p = Core.preferences();
        p.setFontScale(delta == 0 ? 1.0 : p.fontScale() + delta);
        views.toasts().tell(window, I18n.t("windowShortcuts.textSize", Math.round(p.fontScale() * 100)));
    }

    /** Archiving (or not) or reading (or not) the chat the window shows; true even with none: nothing for the window to do. */
    private boolean openChat(KeyAction action) {
        String id = place().chatId();
        ChatService svc = views.service();
        Chat c = id == null ? null : svc.chat(id);
        if (c == null) return true;
        if (action == KeyAction.ARCHIVE) {
            boolean was = c.archived();
            var _ = svc.setArchived(c.id(), !was);
            views.toasts().tell(window, I18n.t(was ? "windowShortcuts.unarchived" : "windowShortcuts.archived"));
        } else if (c.isUnread()) {
            svc.markRead(c.id());
        } else {
            var _ = svc.setMarkedUnread(c.id(), true);
        }
        return true;
    }
}
