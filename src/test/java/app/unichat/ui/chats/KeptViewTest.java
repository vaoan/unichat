package app.unichat.ui.chats;

import app.unichat.api.WindowState.View;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The window's list as the core keeps it, and back: every list the core names is one the window shows. */
class KeptViewTest {
    @Test
    void eachListOfTheWindowIsOneOfTheCores() {
        assertEquals(View.INBOX, KeptView.toCore(ChatFilter.DEFAULT, false));
        assertEquals(View.UNREAD, KeptView.toCore(ChatFilter.DEFAULT.withUnreadOnly(true), false));
        assertEquals(View.FAVORITES, KeptView.toCore(ChatFilter.DEFAULT.withView(ChatFilter.View.FAVORITES), false));
        assertEquals(View.LOW_PRIORITY, KeptView.toCore(ChatFilter.DEFAULT.withView(ChatFilter.View.LOW_PRIORITY), false));
        assertEquals(View.ARCHIVED, KeptView.toCore(ChatFilter.DEFAULT.withView(ChatFilter.View.ARCHIVE), false));
        assertEquals(View.FOLDERS, KeptView.toCore(ChatFilter.DEFAULT.withView(ChatFilter.View.ARCHIVE), true), "folders cover the list");
    }

    @Test
    void eachListOfTheCoreGoesBackAsItCame() {
        for (View v : View.values()) {
            if (v != View.FOLDERS) assertEquals(v, KeptView.toCore(KeptView.toWindow(v), false), v.name());
        }
        assertEquals(ChatFilter.DEFAULT, KeptView.toWindow(View.FOLDERS), "the folders are opened apart");
    }

    /** A network or account chosen in the rail is the window's own: the core keeps only the list. */
    @Test
    void theNetworkIsTheWindowsOwn() {
        assertEquals(View.FAVORITES, KeptView.toCore(ChatFilter.DEFAULT.withView(ChatFilter.View.FAVORITES).withNetwork(Network.TELEGRAM), false));
    }
}
