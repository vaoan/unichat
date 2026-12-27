package app.unichat.matrix;

import app.unichat.support.Threads;
import app.unichat.model.Chat;
import app.unichat.service.ChatService.Listener;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;


/** What every part of the Matrix service shares: the connection, the rooms, the background threads and the listeners. */
final class MatrixCore {
    final MatrixClient client;
    final SyncProcessor proc;
    final String userId;
    final String serverName;
    final String accessToken;
    private final AtomicLong txnCounter = new AtomicLong();
    volatile boolean running;
    volatile boolean initialSyncDone;
    /** The choices are as the cloud has them: its first round of the session is in, or there's no cloud. */
    volatile boolean preferencesSettled;
    /**
     * Background work (sends, downloads, bot commands). Platform threads, not virtual ones: almost everything here
     * takes {@code synchronized (proc)} or a bot lock, and on Java 21 a virtual thread blocked on a monitor pins its
     * carrier. With as many waiters as CPU cores, nothing else could run: a bot command waiting for its own send
     * froze all background work.
     */
    final ExecutorService io = Executors.newCachedThreadPool(Threads.daemon("matrix-io"));
    /** The bridges' word on what we send. */
    final SendStatuses statuses = new SendStatuses();
    final List<Listener> listeners = new CopyOnWriteArrayList<>();

    MatrixCore(MatrixClient client, SyncProcessor proc, String userId, String serverName, String accessToken) {
        this.client = client;
        this.proc = proc;
        this.userId = userId;
        this.serverName = serverName;
        this.accessToken = accessToken;
    }

    String newTxnId() {
        return "uc" + System.currentTimeMillis() + "." + txnCounter.incrementAndGet();
    }

    @Nullable Chat chat(String chatId) {
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            return r == null ? null : r.chat;
        }
    }

    void fire(java.util.function.Consumer<Listener> call) {
        for (Listener l : listeners) {
            try {
                call.accept(l);
            } catch (RuntimeException e) {
                System.err.println("Listener failed: " + e);
            }
        }
    }

    @FunctionalInterface
    interface IoAction { void run() throws Exception; } // NOPMD: SignatureDeclareThrowsException, a callback: any request, failing as it does

    CompletableFuture<Void> run(IoAction action) {
        return CompletableFuture.runAsync(() -> {
            try {
                action.run();
            } catch (CompletionException e) {
                throw e;
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, io);
    }

    <T extends @Nullable Object> CompletableFuture<T> call(java.util.concurrent.Callable<T> call) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return call.call();
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }, io);
    }
}
