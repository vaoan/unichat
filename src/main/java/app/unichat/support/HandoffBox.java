package app.unichat.support;

import java.io.IOException;
import java.util.List;

/**
 * Where the person's computers ask each other in ({@link HandoffRequest}): the vault, sealed, so only the person's own
 * computers read or write it ({@code cloud}). Every call reaches the account at once and blocks until it answered. One
 * that can't now, as expected, fails with {@link NotNow} ({@link Closed}: the vault isn't open here; {@link Busy}: a round
 * held the vault longer than a call waits): asked again later, never a failure to log. Any other IOException is one.
 */
public interface HandoffBox {
    /** Not now, as expected: looked at again later, never said as a failure. */
    abstract class NotNow extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        NotNow(String why) {
            super(why);
        }
    }

    /** The vault isn't open here (none, not yet, or no account). */
    final class Closed extends NotNow {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        public Closed() {
            super("The vault isn't open here");
        }
    }

    /** A round held the vault for longer than a call waits for its turn. */
    final class Busy extends NotNow {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        public Busy() {
            super("The vault was busy with a round");
        }
    }

    /** This computer's ask, written now in place of its last one (its machine and name are this computer's). */
    void post(HandoffRequest ask) throws IOException;

    /** This computer's ask taken back (answered, or over). */
    void withdraw() throws IOException;

    /** The asks of the person's other computers addressed to this one, read now, none past its end. */
    List<HandoffRequest> addressedHere() throws IOException;

    /** Whether another computer has an ask in the vault at all, to whomever: one listing, nothing opened (looked at often). */
    boolean anyAsked() throws IOException;

    /** No vault: nothing goes anywhere. */
    HandoffBox NONE = new HandoffBox() {
        @Override public void post(HandoffRequest ask) throws IOException { throw new Closed(); }

        @Override public void withdraw() throws IOException { throw new Closed(); }

        @Override public List<HandoffRequest> addressedHere() throws IOException { throw new Closed(); }

        @Override public boolean anyAsked() throws IOException { throw new Closed(); }
    };
}
