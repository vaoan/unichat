package app.unichat.wire;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.Semaphore;

/**
 * Work done a few at a time, however many ask at once: the rest wait their turn, in the order they came. The core
 * builds answers this way ({@link WireServer.Limits#answering}): each is a tree and its bytes, megabytes for a chat
 * list, and dozens asked at once ran it out of memory.
 */
final class Turns {
    /** Work that may fail as writing does. */
    @FunctionalInterface
    interface Work<T> {
        T run() throws IOException;
    }

    private final Semaphore free;

    /** {@code at} at once. */
    Turns(int at) {
        this.free = new Semaphore(at, true);
    }

    /**
     * What {@code work} gives, done in its turn. Stopped while waiting (the core closing), it does nothing: the thread
     * keeps being interrupted and the wait ends as an {@link InterruptedIOException}.
     */
    <T> T take(Work<T> work) throws IOException {
        try {
            free.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            InterruptedIOException stopped = new InterruptedIOException("Stopped waiting for a turn");
            stopped.initCause(e);
            throw stopped;
        }
        try {
            return work.run();
        } finally {
            free.release();
        }
    }

    /** How many wait for their turn. */
    int waiting() {
        return free.getQueueLength();
    }
}
