package app.unichat.service;

import app.unichat.model.Account;
import app.unichat.model.Contact;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A {@link ListedService} whose contacts the test gives (by network), and that records what new chat asks of the bridge
 * (each a line: "contacts wa1", "search an", "resolve +34600112233", "openDm c34"). Each search waits for the test to
 * answer it ({@link #searches}); a lookup finds what {@link #resolves} says, a direct chat is {@code !dm-<contact>}
 * unless the contact has one.
 */
public class ContactsService extends ListedService {
    /** A search the bridge was asked, and its answer, for the test to give. */
    public record Search(String query, CompletableFuture<List<Contact>> answer) {}

    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final List<Search> searches = new CopyOnWriteArrayList<>();
    private final Map<Network, ContactSupport> support = new ConcurrentHashMap<>();
    private final Map<Network, List<Contact>> contacts = new ConcurrentHashMap<>();
    private final Map<String, Contact> found = new ConcurrentHashMap<>();
    private volatile CompletableFuture<Void> lookups = CompletableFuture.completedFuture(null);

    private final java.util.Set<Listener> listeners = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicReference<@Nullable Runnable> beforeAdding = new java.util.concurrent.atomic.AtomicReference<>();
    private volatile boolean contactsFail;

    /** How many listeners are on it now. */
    public int listeners() { return listeners.size(); }

    /** The next listener added runs {@code r} first, as it's being added (a race staged where the code adds it). */
    public void beforeNextListener(Runnable r) { beforeAdding.set(r); }

    /** Asking for the contacts fails from now. */
    public void contactsFail() { contactsFail = true; }

    @Override public void addListener(Listener l) {
        Runnable r = beforeAdding.getAndSet(null);
        if (r != null) r.run();
        listeners.add(l);
        super.addListener(l);
    }

    @Override public void removeListener(Listener l) {
        listeners.remove(l);
        super.removeListener(l);
    }

    /** What new chat asked so far, in order. */
    public List<String> calls() { return List.copyOf(calls); }

    /** The searches asked so far, in order. */
    public List<Search> searches() { return List.copyOf(searches); }

    /** What {@code n}'s bridge can do from now: list its contacts, search them (both, unless told). */
    public void supports(Network n, boolean list, boolean search) { support.put(n, new ContactSupport(list, search)); }

    /** {@code n}'s contact list from now. */
    public void contactsOf(Network n, Contact... c) { contacts.put(n, List.of(c)); }

    /** A lookup of {@code identifier} finds {@code c}. */
    public void resolves(String identifier, Contact c) { found.put(identifier, c); }

    /** Lookups answer only once {@code gate} completes. */
    public void holdLookups(CompletableFuture<Void> gate) { lookups = gate; }

    @Override public CompletableFuture<ContactSupport> contactSupport(Account account) {
        return CompletableFuture.completedFuture(support.getOrDefault(account.network(), new ContactSupport(true, true)));
    }

    @Override public CompletableFuture<List<Contact>> contacts(Account account) {
        calls.add("contacts " + account.id());
        if (contactsFail) return CompletableFuture.failedFuture(new java.io.IOException("the bridge didn't answer"));
        return CompletableFuture.completedFuture(contacts.getOrDefault(account.network(), List.of()));
    }

    @Override public CompletableFuture<List<Contact>> searchContacts(Account account, String query) {
        calls.add("search " + query);
        CompletableFuture<List<Contact>> answer = new CompletableFuture<>();
        searches.add(new Search(query, answer));
        return answer;
    }

    @Override public CompletableFuture<@Nullable Contact> resolveContact(Account account, String identifier) {
        calls.add("resolve " + identifier);
        return lookups.thenApply(x -> found.get(identifier));
    }

    @Override public CompletableFuture<String> openDm(Account account, Contact contact) {
        calls.add("openDm " + contact.id());
        String room = contact.dmRoomId();
        return CompletableFuture.completedFuture(room != null ? room : "!dm-" + contact.id());
    }
}
