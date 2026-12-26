package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.NewChat;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Contact;
import app.unichat.model.Network;
import app.unichat.support.Errors;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * One window's {@link NewChat}: started afresh each time its sheet becomes new chat, ended when it leaves it. It asks the
 * bridge for what the chosen account can do and its contacts, searches them after a pause, looks up what was typed and
 * waits for the room the bridge makes; an answer to anything older than what the window asks now is dropped.
 */
final class NewChats implements NewChat {
    /** How long the typing pauses before the bridge is asked. */
    static final long PAUSE_MS = 300;
    /** How long the room the bridge makes is waited for before the window is only told it's being made. */
    static final long ROOM_WAIT_MS = 30_000;
    private static final String NETWORK = "network:";
    private static final String ACCOUNT = "account:";
    private static final String CONTACT = "contact:";
    private static final ChatService.ContactSupport NOTHING = new ChatService.ContactSupport(false, false);

    /** A row and what picking it opens: a contact, or the text a typed row was made for (null for a contact's). */
    private record Found(ContactRow row, @Nullable Contact contact, @Nullable String typed) {}

    /** The room awaited: what hears it arrive, and what ends the wait. */
    private record Waiting(String roomId, ChatService.Listener heard, Runnable cancel) {
        void end(ChatService svc) {
            svc.removeListener(heard);
            cancel.run();
        }
    }

    private final WindowViews views;
    private final String window;
    private volatile @Nullable Runnable listener;

    // All below guarded by this.
    /** Whether the window's sheet is new chat and these are its state. */
    private boolean open;
    private List<Network> networks = List.of();
    private @Nullable Network network;
    private List<Account> accounts = List.of();
    private @Nullable Account account;
    private ChatService.ContactSupport support = NOTHING;
    private List<Contact> all = List.of();
    private boolean loading;
    private String query = "";
    private List<Found> rows = List.of();
    private @Nullable String status;
    private boolean searching;
    private boolean opening;
    /** Counted so an answer to something older is dropped: each account chosen, each text typed, each opening of the sheet. */
    private int loads;
    private int searches;
    private int sheets;
    private @Nullable Runnable pause;
    private @Nullable Waiting waiting;

    NewChats(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    private ChatService svc() { return views.service(); }

    /** {@code window} moved to {@code place}: the sheet opened starts afresh, and one left ends what it waited for. */
    void placed(Place place) {
        if (place.sheet().kind() == Sheet.Kind.NEW_CHAT) startIfShown(place);
        else end();
    }

    /** The sheet is the window's (a place kept from before, a window come back) though no move said so: it starts. */
    private void startIfShown(Place place) {
        if (place.sheet().kind() != Sheet.Kind.NEW_CHAT || views.stopped()) return; // a session ended starts nothing
        List<Account> every = svc().accounts(); // read before the lock: nothing of the service's is called holding it
        Account load;
        synchronized (this) {
            if (open) return;
            open = true;
            sheets++;
            query = "";
            opening = false;
            searching = false;
            loading = false;
            support = NOTHING;
            all = List.of();
            rows = List.of();
            network = null;
            accounts = List.of();
            account = null;
            Network shown = place.sheet().network();
            networks = connectedNetworks(every, shown != null ? shown : place.network());
            load = networks.isEmpty() ? null : network(every, networks.getFirst());
            if (load == null) status = I18n.t("newChat.connectFirst");
        }
        if (load != null) load(load);
        tell();
    }

    /** The window left the sheet, or went, or the session ended: nothing it waited for comes to it. */
    void end() {
        Waiting w;
        Runnable p;
        synchronized (this) {
            if (!open) return;
            open = false;
            sheets++;
            loads++;
            searches++;
            w = waiting;
            waiting = null;
            p = pause;
            pause = null;
            all = List.of(); // what was loaded goes with the sheet: it's loaded again when it opens
            rows = List.of();
            opening = false;
        }
        if (w != null) w.end(svc());
        if (p != null) p.run();
    }

    /** How many contacts are kept now (tests). */
    synchronized int contactsKept() { return all.size(); }

    private void ensureStarted() { startIfShown(views.states().of(window).place()); }

    /** The networks with a connected account, Matrix aside, {@code first} first. */
    private static List<Network> connectedNetworks(List<Account> every, @Nullable Network first) {
        Set<Network> out = new LinkedHashSet<>();
        for (Account a : every) if (a.network() == first && connected(a)) out.add(a.network());
        for (Account a : every) if (connected(a)) out.add(a.network());
        return List.copyOf(out);
    }

    private static boolean connected(Account a) {
        return a.status() == AccountStatus.CONNECTED && a.network() != Network.MATRIX;
    }

    /** {@code n} chosen (holding the lock): its connected accounts of {@code every}, the first chosen; the one to load. */
    private Account network(List<Account> every, Network n) {
        network = n;
        accounts = every.stream().filter(a -> a.network() == n && connected(a)).toList();
        Account first = accounts.getFirst();
        account = first;
        return first;
    }

    @Override
    public NewChatView view() {
        ensureStarted();
        synchronized (this) {
            Network n = network;
            List<ChatList.Choice> nets = networks.stream()
                    .map(each -> choice(NETWORK + each.name(), each.displayName(), each == n)).toList();
            Account chosen = account;
            List<ChatList.Choice> accs = accounts.size() < 2 ? List.of()
                    : accounts.stream().map(a -> choice(ACCOUNT + a.id(), a.label(), a.equals(chosen))).toList();
            String a11y = n == null ? I18n.t("newChat.searchPrompt") : I18n.t("newChat.searchA11y", n.displayName());
            return new NewChatView(nets, accs, chosen != null, a11y, rows.stream().map(Found::row).toList(), status,
                    loading || searching || opening || waiting != null);
        }
    }

    private static ChatList.Choice choice(String id, String label, boolean on) {
        return new ChatList.Choice(id, label, on, label);
    }

    @Override
    public void choose(String choiceId) {
        ensureStarted();
        List<Account> every = svc().accounts();
        Account load = null;
        synchronized (this) {
            if (!open) return;
            if (choiceId.startsWith(NETWORK)) {
                Network n = networks.stream().filter(each -> (NETWORK + each.name()).equals(choiceId)).findFirst().orElse(null);
                if (n != null && n != network) load = network(every, n);
            } else if (choiceId.startsWith(ACCOUNT)) {
                Account a = accounts.stream().filter(each -> (ACCOUNT + each.id()).equals(choiceId)).findFirst().orElse(null);
                if (a != null && !a.equals(account)) {
                    account = a;
                    load = a;
                }
            }
        }
        if (load == null) return;
        load(load);
        tell();
    }

    /** {@code a} chosen: what its bridge can do and its contacts are asked, then what's typed is searched again. */
    private void load(Account a) {
        int gen;
        Runnable p;
        synchronized (this) {
            gen = ++loads;
            searches++;
            p = pause;
            pause = null;
            loading = true;
            searching = false;
            support = NOTHING;
            all = List.of();
            rows = List.of();
            status = I18n.t("common.loading");
        }
        if (p != null) p.run();
        AtomicReference<ChatService.ContactSupport> found = new AtomicReference<>(NOTHING);
        var _ = svc().contactSupport(a).thenCompose(s -> {
            found.set(s);
            return s.list() ? svc().contacts(a) : CompletableFuture.completedFuture(List.<Contact>of());
        }).whenComplete((contacts, err) -> {
            if (err == null) loaded(gen, found.get(), contacts);
            else loadFailed(gen);
        });
    }

    /** What the account's bridge can do, or its contacts, couldn't be asked: the sheet says so, searching nothing. */
    private void loadFailed(int gen) {
        synchronized (this) {
            if (gen != loads || !open) return;
            loading = false;
            support = NOTHING;
            all = List.of();
            rows = List.of();
            status = I18n.t("newChat.loadFailed");
        }
        tell();
    }

    private void loaded(int gen, ChatService.ContactSupport s, List<Contact> contacts) {
        synchronized (this) {
            if (gen != loads || !open) return; // another account chosen meanwhile, or the sheet left
            loading = false;
            support = s;
            all = List.copyOf(contacts);
        }
        query();
        tell();
    }

    @Override
    public void search(String text) {
        ensureStarted();
        synchronized (this) {
            if (!open) return;
            query = text;
            query(); // in the same turn of the lock: the rows are always the text's
        }
        tell();
    }

    /** The rows for what's typed: the contacts loaded that match at once, the bridge asked after the pause. */
    private synchronized void query() {
        Runnable before = pause;
        pause = null;
        int gen = ++searches;
        searching = false;
        rows = List.of();
        Account acc = account;
        Network n = network;
        if (acc == null || n == null) status = I18n.t("newChat.connectFirst");
        else if (loading) status = I18n.t("common.loading");
        else if (!support.list() && !support.search()) status = unavailable(n);
        else find(gen, acc, n);
        if (before != null) before.run(); // a timer's cancel: the core's Later, never the service
    }

    /** Holding the lock: what's typed found among the contacts, and the bridge's search waiting for the pause. */
    private void find(int gen, Account acc, Network n) {
        String q = query.strip();
        List<Found> out = new ArrayList<>();
        if (ContactMatching.looksLikeIdentifier(q)) out.add(typed(q));
        if (q.isEmpty()) {
            all.forEach(c -> out.add(found(c)));
            rows = List.copyOf(out);
            status = all.isEmpty() && support.search() ? I18n.t("newChat.typeToSearch", n.displayName()) : null;
            return;
        }
        List<Contact> local = ContactMatching.matching(all, q);
        local.forEach(c -> out.add(found(c)));
        rows = List.copyOf(out);
        if (!support.search()) {
            status = rows.isEmpty() ? I18n.t("newChat.noResults") : null;
            return;
        }
        searching = true;
        status = I18n.t("newChat.searching");
        pause = views.later().after(PAUSE_MS, () -> ask(gen, acc, q, local));
    }

    private static String unavailable(Network n) {
        return n == Network.DISCORD ? I18n.t("newChat.discordHint") : I18n.t("newChat.noSearch", n.displayName());
    }

    private static Found typed(String q) {
        String name = I18n.t("newChat.writeTo", q);
        return new Found(row(TYPED, name, "", new ChatList.Picture(Formats.initials(name), Formats.color(q), null, null)), null, q);
    }

    private static Found found(Contact c) {
        return new Found(row(CONTACT + c.id(), c.name(), ContactMatching.detail(c),
                new ChatList.Picture(Formats.initials(c.name()), Formats.color(c.id()), null, null)), c, null);
    }

    /** A row, what a screen reader says for it worded here: the name, then what tells it apart. */
    private static ContactRow row(String id, String name, String detail, ChatList.Picture picture) {
        return new ContactRow(id, name, detail, picture, detail.isEmpty() ? name : name + ", " + detail);
    }

    /** The pause ended with {@code q} still the text: the bridge is asked. */
    private void ask(int gen, Account acc, String q, List<Contact> local) {
        synchronized (this) {
            if (gen != searches) return;
            pause = null;
        }
        var _ = svc().searchContacts(acc, q).whenComplete((more, err) -> answered(gen, acc.network(), local, more, err));
    }

    private void answered(int gen, Network n, List<Contact> local, @Nullable List<Contact> more, @Nullable Throwable err) {
        synchronized (this) {
            if (gen != searches) return; // an older text's: the rows are the latest's
            searching = false;
            boolean none = rows.isEmpty();
            if (err != null || more == null) {
                if (err != null && Errors.unwrap(err) instanceof UnsupportedOperationException) {
                    support = new ChatService.ContactSupport(support.list(), false);
                    status = none ? I18n.t("newChat.noSearchShort", n.displayName()) : null;
                } else {
                    status = none ? I18n.t("newChat.searchFailed") : null;
                }
            } else {
                List<Found> out = new ArrayList<>(rows);
                ContactMatching.merged(local, more).stream().skip(local.size()).forEach(c -> out.add(found(c)));
                rows = List.copyOf(out);
                status = rows.isEmpty() ? I18n.t("newChat.noResults") : null;
            }
        }
        tell();
    }

    @Override
    public void pick(String rowId) {
        ensureStarted();
        Account acc;
        Found row;
        String typed;
        int sheet;
        synchronized (this) {
            acc = account;
            row = rows.stream().filter(f -> f.row().id().equals(rowId)).findFirst().orElse(null);
            if (!open || opening || waiting != null || acc == null || row == null) return; // one at a time
            opening = true;
            status = I18n.t("newChat.opening");
            String offered = row.typed();
            typed = offered != null ? offered : query.strip(); // what the row was made for, never what was typed since
            sheet = sheets;
        }
        tell();
        Contact known = row.contact();
        CompletableFuture<@Nullable Contact> contact = known != null ? CompletableFuture.completedFuture(known)
                : svc().resolveContact(acc, ContactMatching.normalizeIdentifier(typed));
        var _ = contact.thenCompose(c -> {
            if (c == null) throw new CompletionException(new IllegalArgumentException("not found"));
            return svc().openDm(acc, c);
        }).whenComplete((roomId, err) -> opened(sheet, acc.network(), typed, roomId, err));
    }

    private void opened(int sheet, Network n, String typed, @Nullable String roomId, @Nullable Throwable err) {
        synchronized (this) {
            if (sheet != sheets) return; // the sheet was left meanwhile: nothing opens
            if (err != null || roomId == null) {
                opening = false; // a room on its way keeps it until the wait is there (await), or a second pick opens another
                status = err != null && Errors.unwrap(err) instanceof IllegalArgumentException ? I18n.t("newChat.notFound", typed, n.displayName())
                        : I18n.t("newChat.openFailed");
            }
        }
        if (err != null || roomId == null) tell();
        else await(sheet, roomId);
    }

    /** The bridge gave {@code roomId}: opened now if it's here, else once it arrives within {@link #ROOM_WAIT_MS}. */
    private void await(int sheet, String roomId) {
        Waiting[] mine = new Waiting[1];
        ChatService.Listener heard = new ChatService.Listener() {
            @Override public void chatsChanged() { arrived(mine[0]); }
        };
        synchronized (this) {
            if (sheet != sheets) return;
            status = I18n.t("newChat.creating");
            Runnable cancel = views.later().after(ROOM_WAIT_MS, () -> timedOut(mine[0]));
            mine[0] = new Waiting(roomId, heard, cancel);
            waiting = mine[0];
            opening = false; // only now: the wait is there, which a second pick finds
        }
        svc().addListener(heard);
        boolean ended;
        synchronized (this) {
            ended = waiting != mine[0]; // the sheet left while the listener was added: its end removed nothing
        }
        if (ended) {
            svc().removeListener(heard);
            return;
        }
        tell();
        arrived(mine[0]); // here already, or come while the listener was added
    }

    /** The chats changed while {@code w} waited: its room come, the sheet closes and it opens. */
    private void arrived(@Nullable Waiting w) {
        if (w == null || svc().chat(w.roomId()) == null) return;
        synchronized (this) {
            if (waiting != w) return;
            waiting = null;
        }
        w.end(svc());
        views.states().of(window).closeSheet();
        views.opening().openChat(window, w.roomId());
    }

    /** {@code w}'s room never came in time: the window is told it's being made, and the sheet closes. */
    private void timedOut(@Nullable Waiting w) {
        synchronized (this) {
            if (w == null || waiting != w) return;
            waiting = null;
        }
        w.end(svc());
        views.states().of(window).closeSheet();
        views.toasts().tell(window, I18n.t("newChat.creatingToast"));
    }

    @Override
    public void onChanged(@Nullable Runnable l) {
        listener = l;
    }

    private void tell() {
        Runnable l = listener;
        if (l != null) l.run();
    }
}
