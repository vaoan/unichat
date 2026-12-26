package app.unichat.api;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's "Load older chats" as the core asks it: the warning sheet for the networks its place's sheet names
 * ({@link WindowState.Sheet.Kind#OLDER_CHATS}: its network, or every bridged one with an account for none), what each
 * network's step will do, and the run of those that run. A window draws the {@link #view} with the networks the person
 * ticked, asks it again on each tick, and tells the core Load ({@link #load}) or closes the sheet; the run's progress and
 * answers are the bars' task line ({@link Bars#tasks}).
 */
public interface LoadOlderChats {
    /** The id of the menu item that opens the sheet ({@link #offer}). */
    String OFFER = "older";

    /**
     * The sheet: its {@code title}, each network's {@code plans} in the order they'd run, the line about the traffic, the
     * Load and Cancel buttons' labels, and whether Load would run anything ({@code loadable}).
     */
    record OlderChatsView(String title, List<OlderChatsPlan> plans, String traffic, String load, String cancel, boolean loadable) {}

    /**
     * What one network's step will do: its {@code name}, the {@code lines} that say it, the box to tick for a risky one
     * ({@code tick}, null for none: it runs only ticked) with its warning ({@code risk}), and what a screen reader says.
     */
    record OlderChatsPlan(Network network, String name, List<String> lines, @Nullable String tick, @Nullable String risk, String a11y) {}

    /** The sheet as it is, with {@code ticked} the risky networks the person ticked; no plans when the window shows no such sheet. */
    OlderChatsView view(List<Network> ticked);

    /**
     * Load, with {@code ticked} ticked: the plans that run (none in its pause, no risky one unticked) run one network at a
     * time, and the sheet closes. With nothing to run, or no such sheet shown (closed meanwhile), nothing happens.
     * Answers once the run is asked: its progress and answers are the task bars', a failure of the whole run a toast.
     */
    CompletableFuture<Void> load(List<Network> ticked);

    /**
     * The menu item that opens the sheet for {@code network} (null: every bridged one with an account), id {@link #OFFER}:
     * null when none of them has a step to run, disabled and saying so while a run is under way.
     */
    @Nullable MenuItem offer(@Nullable Network network);
}
