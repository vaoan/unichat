package app.unichat.support;

import java.io.IOException;
import java.util.List;

/**
 * Where the person's computers ask each other in ({@link HandoffRequest}): the vault, sealed, so only the person's own
 * computers read or write it ({@code cloud}). Every call reaches the account at once and blocks until it answered; each
 * fails with an IOException while the vault isn't open here.
 */
public interface HandoffBox {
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
        @Override public void post(HandoffRequest ask) throws IOException { throw new IOException("No vault"); }

        @Override public void withdraw() throws IOException { throw new IOException("No vault"); }

        @Override public List<HandoffRequest> addressedHere() throws IOException { throw new IOException("No vault"); }

        @Override public boolean anyAsked() throws IOException { throw new IOException("No vault"); }
    };
}
