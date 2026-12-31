package app.unichat;

import app.unichat.assist.WritingStyle;
import app.unichat.cloud.CloudInputs;
import app.unichat.cloud.EntryFamily;
import app.unichat.matrix.FavouriteCopies;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.service.KeptChoices;
import app.unichat.service.LeftChats;
import app.unichat.service.SyncedDrafts;
import app.unichat.service.SyncedServers;
import app.unichat.service.SyncedUnread;
import app.unichat.service.WindowStates;
import app.unichat.service.picks.Libraries;
import app.unichat.service.picks.SyncedLibrary;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What else the person keeps that the cloud carries merged ({@link CloudInputs.Kept}), from each of its owners: with
 * the settings which chats are marked unread ({@link SyncedUnread}) and which Discord servers come in
 * ({@link SyncedServers}); in the vault each chat's draft ({@link SyncedDrafts}) and the chats deleted ({@link LeftChats}); with what
 * the AI learned, the corrections it learned from and the style's past versions ({@link WritingStyle}); and the media
 * library ({@link SyncedLibrary}) with its favourites' own copies ({@link FavouriteCopies}).
 */
public final class CloudKept {
    private CloudKept() {}

    /** The Discord servers turned on or off ({@link SyncedServers}), with the settings. */
    public static final String SERVERS = "g";
    /** The chats deleted or left ({@link LeftChats}), only in the vault. */
    public static final String LEFT = "x";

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
        SyncedLibrary kept = new SyncedLibrary(library);
        List<EntryFamily> settings = new ArrayList<>(List.of(new EntryFamily("u", unread::here, unread::knows, unread::adopt)));
        List<EntryFamily> written = new ArrayList<>(List.of(new EntryFamily("d", drafts::here, drafts::knows, drafts::adopt),
            EntryFamily.whole("l", style::learnedEntries, style::adoptLearned)));
        if (svc instanceof KeptChoices k) {
            SyncedServers servers = k.discordServers();
            settings.add(EntryFamily.whole(SERVERS, servers::here, servers::adopt));
            LeftChats left = k.leftChats();
            written.add(new EntryFamily(LEFT, left::here, left::knows, left::adopt)); // sealed: a planted one can't remove a chat
        }
        return new CloudInputs.Kept(List.copyOf(settings), List.copyOf(written),
            List.of(EntryFamily.whole("h", style::historyEntries, style::adoptHistory)),
            EntryFamily.whole("m", kept::here, kept::adopt),
            new CloudInputs.Copies(copies, () -> favourites(library), names -> {
                names.forEach(name -> FavouriteCopies.arrived(copies, name));
                if (svc instanceof app.unichat.service.KeptCopies k) k.copiesArrived(names);
            }));
    }
}
