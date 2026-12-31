package app.unichat.cloud;

import app.unichat.api.Computer;

import app.unichat.support.SharedSession;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** What the app hands {@link Cloud#create} of its own: what chats say, and what only the vault carries. */
public interface CloudInputs {
    /**
     * What chats say, kept on every computer ({@link TextSync}).
     *
     * @param dir where they're kept here
     * @param made a file in a chat's folder made from them (their readable copy): it doesn't go up as media
     * @param arrived told the chats (their keys) that something came for from another computer
     */
    record Texts(Path dir, Predicate<Path> made, Consumer<Set<String>> arrived) {}

    /**
     * What else is personal, which only the vault carries ({@link VaultParts}).
     *
     * @param pins the pinned messages, as {@code pinned-messages.json} holds them
     * @param adoptPins takes another computer's in their place, at once
     * @param transcripts the voice notes' transcripts' folder
     * @param signedHere what is signed in on this computer now, for its file in the vault ({@link Computers})
     * @param sessions each cookie/token bridge's logins here, values included ({@link SessionsPart}); a bridge left out
     *                 couldn't be read
     * @param sessionsArrived the vault's live sessions after each open round (again each round), with this computer's own
     *                        working sessions as that round read them
     */
    record Personal(Supplier<byte[]> pins, Consumer<byte[]> adoptPins, Path transcripts, Supplier<List<Computer.Signed>> signedHere,
                    Supplier<Map<String, List<SharedSession>>> sessions,
                    java.util.function.BiConsumer<List<SharedSession>, List<SharedSession>> sessionsArrived) {}

    /**
     * What else the person keeps, merged per entry with the parts it travels in ({@link EntryFamily}): with the settings
     * (which chats are marked unread), what the person wrote or read, only in the vault (each chat's draft, the corrections
     * the AI learned from and those it hasn't yet: messages of theirs and of others; how far each chat was read and where
     * it was being read: messages named by a hash of what they said), with what the AI learned (the style's past versions), and the
     * media library (favourites, recents, reactions), its own part, with the favourites' own copies.
     */
    record Kept(List<EntryFamily> settings, List<EntryFamily> written, List<EntryFamily> ai, @Nullable EntryFamily library,
                @Nullable Copies copies) {
        /** Nothing more than the settings, the chats' choices and the AI's style (tests of other parts). */
        public static final Kept NONE = new Kept(List.of(), List.of(), List.of(), null, null);
    }

    /**
     * The favourites' own copies ({@link CopiesPart}): the folder they're kept in, each named by its favourite's hash and
     * the file's own extension; the hashes of the favourites now (after the library's round); and who hears the copies that
     * came from another computer in a round, by their names, once (their addresses there aren't this computer's server's).
     */
    record Copies(Path folder, Supplier<Set<String>> wanted, Consumer<Set<String>> arrived) {}
}
