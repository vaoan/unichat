package app.unichat;

import app.unichat.assist.WritingStyle;
import app.unichat.cloud.CloudInputs;
import app.unichat.cloud.EntryFamily;
import app.unichat.matrix.FavouriteCopies;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.service.SyncedDrafts;
import app.unichat.service.SyncedReads;
import app.unichat.service.SyncedScrolls;
import app.unichat.service.SyncedUnread;
import app.unichat.service.WindowStates;
import app.unichat.service.picks.Libraries;
import app.unichat.service.picks.SyncedLibrary;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What else the person keeps that the cloud carries merged ({@link CloudInputs.Kept}), from each of its owners: with
 * the settings which chats are marked unread ({@link SyncedUnread}); in the vault each chat's draft ({@link SyncedDrafts}),
 * the corrections the AI learned from and those it hasn't yet ({@link WritingStyle}), how far each chat was read
 * ({@link SyncedReads}) and where it was being read ({@link SyncedScrolls}): they name messages by a hash of what they
 * said; with what the AI learned the style's past versions; and the media library ({@link SyncedLibrary}) with its
 * favourites' own copies ({@link FavouriteCopies}).
 */
public final class CloudKept {
    private CloudKept() {}

    /** The names of the favourites' copies ({@link FavouriteCopies#name}), of every sticker and GIF a favourite now. */
    private static Set<String> favourites(MediaLibrary library) {
        Set<String> out = new HashSet<>();
        for (MediaLibrary.Item i : library.allFavorites()) if (i.kind() != MediaLibrary.Kind.EMOJI) out.add(FavouriteCopies.name(i.url()));
        return out;
    }

    /** The core's own: this session's service, the windows' drafts, the AI's style and the library in the data folder. */
    static CloudInputs.Kept of(ChatService svc) {
        return of(svc, WindowStates.shared(), WritingStyle.get(),
            Libraries.at(app.unichat.api.Core.preferences().dir().resolve("media-library.json")), FavouriteCopies.folder());
    }

    /** The same over these (tests: a computer of their own). */
    public static CloudInputs.Kept of(ChatService svc, WindowStates windows, WritingStyle style, MediaLibrary library, Path copies) {
        SyncedDrafts drafts = new SyncedDrafts(svc, windows);
        SyncedUnread unread = new SyncedUnread(svc);
        SyncedReads reads = new SyncedReads(svc);
        SyncedScrolls scrolls = new SyncedScrolls(svc, windows);
        SyncedLibrary kept = new SyncedLibrary(library);
        return new CloudInputs.Kept(
            List.of(new EntryFamily("u", unread::here, unread::knows, unread::adopt)),
            List.of(new EntryFamily("d", drafts::here, drafts::knows, drafts::adopt), new EntryFamily("k", style::learnedEntries, style::learnedKnows, style::adoptLearned),
                new EntryFamily("c", style::pendingEntries, style::pendingKnows, style::adoptPending),
                new EntryFamily("r", reads::here, reads::knows, reads::adopt), new EntryFamily("s", scrolls::here, scrolls::knows, scrolls::adopt)),
            List.of(EntryFamily.whole("h", style::historyEntries, style::adoptHistory)),
            EntryFamily.whole("m", kept::here, kept::adopt),
            new CloudInputs.Copies(copies, () -> favourites(library), names -> {
                names.forEach(name -> FavouriteCopies.arrived(copies, name));
                if (svc instanceof app.unichat.service.KeptCopies k) k.copiesArrived(names);
            }));
    }
}
