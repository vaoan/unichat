package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * One window's new chat sheet as the core runs it ({@link #view}): the networks with a connected account to choose
 * from, that network's accounts when it has several, then the contacts the search finds. The core searches, looks up a
 * typed number or username, opens the chat and closes the sheet; a window draws the view as it comes, again at each
 * {@link #onChanged}, and tells the core what the person chose, typed and picked. It starts afresh each time the
 * window's sheet becomes {@link WindowState.Sheet.Kind#NEW_CHAT}. Contact names are strangers' text.
 */
public interface NewChat {
    /** The id of the row offering to write to what was typed (a number, a username). */
    String TYPED = "typed:";

    /**
     * The sheet as it is: the {@code networks} and {@code accounts} to choose (none when there's only one), whether
     * there is a search to type in and its name for a screen reader, the {@code rows} found, what it says now
     * ({@code status}, null for nothing: loading, searching, a reason there are none) and whether it waits for an answer.
     */
    record NewChatView(List<ChatList.Choice> networks, List<ChatList.Choice> accounts, boolean searchable, String searchA11y,
                       List<ContactRow> rows, @Nullable String status, boolean busy) {}

    /**
     * A contact found, or {@link #TYPED}: its id for {@link #pick}, its name, what tells it apart (a number), its picture
     * and what a screen reader says for it.
     */
    record ContactRow(String id, String name, String detail, ChatList.Picture picture, String a11y) {}

    /** The sheet as it is now. */
    NewChatView view();

    /** The person chose {@code choiceId}: {@code network:<Network>} or {@code account:<id>}. One not offered changes nothing. */
    void choose(String choiceId);

    /**
     * The person typed {@code text}: the contacts loaded that match show at once, and the bridge is asked after a pause of
     * 300 ms with no more typing. An answer to an older text is dropped.
     */
    void search(String text);

    /**
     * The person picked row {@code rowId}: what was typed is looked up first, then the chat with the contact is opened, or
     * made by the bridge and opened once it arrives (the sheet closes then). After 30 s the window is only told it's
     * being made, and the sheet closes; one closed meanwhile never opens it. One pick at a time; an id it doesn't have
     * changes nothing.
     */
    void pick(String rowId);

    /** Hears that the view changed (ask {@link #view} again); null stops. */
    void onChanged(@Nullable Runnable listener);
}
