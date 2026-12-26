package app.unichat.ui.chats;

import app.unichat.api.LoadOlderChats;
import app.unichat.api.MenuItem;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.ui.KeptPlace;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * What the rail's network menu and the command bar offer of "Load older chats", as the core offers it
 * ({@link LoadOlderChats#offer}), and opening its sheet: the window's place gets it, and the window draws it
 * ({@link OlderChatsSheet}). Nothing loads from here.
 */
public final class OlderChatsLauncher {
    private final LoadOlderChats older;
    private final KeptPlace place;

    public OlderChatsLauncher(LoadOlderChats older, KeptPlace place) {
        this.older = older;
        this.place = place;
    }

    /** The item for {@code n}'s menu as the core offers it now (null: none). */
    @Nullable MenuItem offer(Network n) {
        return older.offer(n);
    }

    /**
     * The command bar's "Load older chats", for the network the list shows ({@code shown}, null for all), read as the bar
     * opens: only while the core offers it and it can be chosen (the bar has no disabled entries).
     */
    public List<CommandBar.Command> commands(Supplier<@Nullable Network> shown) {
        Network n = shown.get();
        MenuItem item = older.offer(n);
        if (item == null || !item.enabled()) return List.of();
        return List.of(new CommandBar.Command(item.label(), "", () -> open(n)));
    }

    /** The sheet for {@code n} (null: every network), put in the window's place. */
    public void open(@Nullable Network n) {
        place.move(s -> s.showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, n, "")));
    }
}
