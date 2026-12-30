package app.unichat.cloud;

import app.unichat.api.Computer;

import app.unichat.support.SharedSession;

import java.nio.file.Path;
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
     *                        values as that round read them: their hash by account key ({@link SharedSession#valuesHash})
     */
    record Personal(Supplier<byte[]> pins, Consumer<byte[]> adoptPins, Path transcripts, Supplier<List<Computer.Signed>> signedHere,
                    Supplier<Map<String, List<SharedSession>>> sessions,
                    java.util.function.BiConsumer<List<SharedSession>, Map<String, String>> sessionsArrived) {}
}
