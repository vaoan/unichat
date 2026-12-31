package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** The person's cloud as the window sees it: how syncing goes, the computers that share it, and its vault. */
public interface CloudSync {
    /**
     * The vault, as this computer stands with it: none in the account (today's plain round); there but not opened here, or
     * this computer chose to go on without it (nothing personal goes up, plain or sealed); open (everything personal goes
     * sealed); or this computer's way in was taken away (nothing is sent); or the vault changed in a way nothing this
     * computer holds vouches for (a generation raised through the account: nothing is sent, its key kept, until a change
     * it can follow comes or a way in opens it); or the vault this computer holds is gone from the account with nothing
     * saying it was turned off (its file deleted by hand: nothing is sent, until the person says to go back to plain).
     * Media goes by its own switch in every one.
     */
    enum VaultState { NONE, LOCKED, DECLINED, OPEN, REMOVED, UNRECOGNIZED, MISSING }

    /**
     * For the settings page: connected or not, when the last round worked, why the last one didn't, what went up, and
     * whether the last round left media waiting because nobody could see Unichat ({@link Seen}).
     */
    record Status(boolean connected, @Nullable Instant lastSync, @Nullable String error, int uploaded, int waiting,
                         @Nullable Activity now, int retrying, @Nullable Instant nextRetry, int conflicts,
                         @Nullable Instant lastVerified, VaultState vault, Moving moving, @Nullable Notice vaultNotice,
                         boolean mediaPaused) {
        public static final Status OFF = new Status(false, null, null, 0, 0);

        @SuppressWarnings("PMD.ExcessiveParameterList") // the record's own components, less the last
        public Status(boolean connected, @Nullable Instant lastSync, @Nullable String error, int uploaded, int waiting,
                      @Nullable Activity now, int retrying, @Nullable Instant nextRetry, int conflicts,
                      @Nullable Instant lastVerified, VaultState vault, Moving moving, @Nullable Notice vaultNotice) {
            this(connected, lastSync, error, uploaded, waiting, now, retrying, nextRetry, conflicts, lastVerified, vault, moving,
                vaultNotice, false);
        }

        public Status(boolean connected, @Nullable Instant lastSync, @Nullable String error, int uploaded, int waiting) {
            this(connected, lastSync, error, uploaded, waiting, null, 0, null, 0, null);
        }

        @SuppressWarnings("PMD.ExcessiveParameterList") // the record's own components, before the vault's
        public Status(boolean connected, @Nullable Instant lastSync, @Nullable String error, int uploaded, int waiting,
                      @Nullable Activity now, int retrying, @Nullable Instant nextRetry, int conflicts,
                      @Nullable Instant lastVerified) {
            this(connected, lastSync, error, uploaded, waiting, now, retrying, nextRetry, conflicts, lastVerified, VaultState.NONE, Moving.NONE, null);
        }

        /**
         * Connected, its first round not over yet and nothing failed: the account is being checked (a first round can
         * take minutes), never to be read as not connected.
         */
        public boolean checking() { return connected && lastSync == null && error == null; }

        public Status doing(Activity a) {
            return new Status(connected, lastSync, error, uploaded, waiting, a, retrying, nextRetry, conflicts, lastVerified, vault, moving,
                vaultNotice, mediaPaused);
        }

        /** The same, saying the vault's state is {@code v}; another state than this one's drops its notice, as a round does. */
        public Status vault(VaultState v) {
            return v == vault ? this : new Status(connected, lastSync, error, uploaded, waiting, now, retrying, nextRetry, conflicts,
                lastVerified, v, moving, null, mediaPaused);
        }
    }

    /** A part of what the vault carries, as the person knows it, and its file (the one place its name is said). */
    enum Part {
        SETTINGS("unichat-settings.json"), AI("unichat-ai.json"), SECRETS("unichat-secrets.json"), PINNED("unichat-pinned.json"),
        TRANSCRIPTS("unichat-transcripts.json"), SESSIONS("unichat-sessions.json"),
        /** The media library: favourite stickers, GIFs and emoji, the recents and how often each emoji reacted. */
        LIBRARY("unichat-library.json"),
        /** What the person wrote: each chat's draft and the corrections the AI learned from. Only the vault carries it. */
        WRITTEN("unichat-written.json");

        /** Where the parts of the settings go in the account, plain or (logically) in the vault. */
        public static final String DIR = "Unichat/Settings";

        private final String file;

        Part(String file) {
            this.file = file;
        }

        /** Its logical path in the account. */
        public String path() {
            return DIR + "/" + file;
        }

        /** Whether it has a plain place in the account (without a vault): the settings, the AI's part and the media library. */
        public boolean plain() { return this == SETTINGS || this == AI || this == LIBRARY; }

        /** The part kept in {@code file}; null for none of ours. */
        public static @Nullable Part of(String file) {
            for (Part p : values()) if (p.file.equals(file)) return p;
            return null;
        }
    }

    /**
     * What the vault left or replaced in a round: its parts that didn't open and went up anew from here, those that didn't
     * open and are left, and the computers whose texts, or whose own file ({@link Computers}), didn't open (machine → its
     * name in the vault, "" when it has none).
     */
    record Notice(List<Part> replaced, List<Part> damaged, Map<String, String> textsDamaged, Map<String, String> computersDamaged) {
        public boolean none() {
            return replaced.isEmpty() && damaged.isEmpty() && textsDamaged.isEmpty() && computersDamaged.isEmpty();
        }
    }

    /**
     * What came into the vault from the plain copies here (how many files, and when the last did), the computers still
     * sending plain, each machine with its computer's name in the vault ("" for one that has none there), and the plain
     * files of parts only the vault carries (their paths in the account: never used, the person's to delete).
     */
    record Moving(int files, @Nullable Instant at, Map<String, String> strays, List<String> planted) {
        public static final Moving NONE = new Moving(0, null, Map.of(), List.of());

        /** A stray's name to show: its computer's in the vault, "" when unknown. */
        public String strayName(String machine) {
            return strays.getOrDefault(machine, "");
        }
    }

    /**
     * The vault's key changed: the new recovery code (shown once; its text form never says it; null when the vault had none), the ways in that went (each
     * method's name: added again by the person), the files that opened with neither key, left as they were, the computers
     * offered nothing because their key changed since this one saw it (machine → its name in the vault: "the key of … changed"),
     * and whether some file couldn't be sealed again (each computer seals its own again as it takes the new key).
     */
    record KeyChanged(@Nullable String code, java.util.Set<String> dropped, List<String> left, Map<String, String> refused, boolean resealFailed) {
        @Override
        public String toString() {
            return "CloudSync.KeyChanged[" + dropped + ", " + left.size() + " left]";
        }
    }

    /** What a round is doing right now, for the page to say: checking a part, or uploading file {@code done} of {@code total}. */
    record Activity(Step step, int done, int total, @Nullable String item, long sent, long size, long bytesPerSecond) {
        public Activity(Step step, int done, int total, @Nullable String item) {
            this(step, done, total, item, 0, 0, 0);
        }
    }

    enum Step { SETTINGS, LEARNED, UPLOADING, VERIFYING }

    Status status();

    /** Runs on the cloud's thread whenever the status changes. */
    void addListener(Runnable r);

    void removeListener(Runnable r);

    /** Syncs now rather than at the next round. */
    CompletableFuture<Status> syncNow();

    /** Sends and fetches the kept texts now. */
    CompletableFuture<Void> textsNow();

    /** The computers sharing this account, this one too. */
    List<Computer> computers();

    VaultControl vault();

    /** Checks now that what's in the account is what was sent. */
    CompletableFuture<Status> verifyNow();
}
