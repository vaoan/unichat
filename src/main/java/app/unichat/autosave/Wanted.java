package app.unichat.autosave;

import app.unichat.model.Message;
import app.unichat.model.SaveKind;
import app.unichat.service.ChatPreferences;

import java.util.Set;

/**
 * What a chat saves: of what others send ({@code theirs}) and of what I send ({@code mine}), each with its own kinds.
 * One rule for saving as it arrives and for exploring the past. Pure.
 */
record Wanted(Set<SaveKind> theirs, Set<SaveKind> mine) {
    static Wanted of(ChatPreferences prefs, String chatId) {
        return new Wanted(prefs.autoSaves(chatId, false), prefs.autoSaves(chatId, true));
    }

    /**
     * The kinds to save of {@code m}, by who sent it; empty: nothing. What I send counts once the server has it: while
     * it's being sent it has a temporary id, and saving it then saved it twice (that id, then its real one).
     */
    Set<SaveKind> of(Message m) {
        if (!m.outgoing()) return theirs;
        return !m.status().onServer() ? Set.of() : mine;
    }

    /** Whether what's said is kept, of others or mine. */
    boolean texts() {
        return theirs.contains(SaveKind.TEXTS) || mine.contains(SaveKind.TEXTS);
    }

    /** The kinds of {@code m} saved as files: all but the texts, which are kept apart ({@link TextKeeping}). */
    Set<SaveKind> files(Message m) {
        Set<SaveKind> kinds = of(m);
        if (!kinds.contains(SaveKind.TEXTS)) return kinds;
        Set<SaveKind> files = java.util.EnumSet.copyOf(kinds);
        files.remove(SaveKind.TEXTS);
        return files;
    }

    /**
     * Whether anything is saved as a file, of others or mine: a chat that only keeps its texts (every chat by default)
     * has no files to save, no mark of what was saved, and no folder for the cloud to walk.
     */
    boolean files() {
        return SaveKind.anyFile(theirs) || SaveKind.anyFile(mine);
    }

    boolean none() {
        return theirs.isEmpty() && mine.isEmpty();
    }
}
