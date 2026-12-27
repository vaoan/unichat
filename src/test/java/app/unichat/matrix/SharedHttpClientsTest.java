package app.unichat.matrix;

import app.unichat.links.LinkInspector;
import app.unichat.login.BridgeLogin;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What the core makes again and again builds no HTTP client: a bridge's sign-in was made on every ask
 * ({@code BridgeAccounts.login}), each with a client of its own, its selector thread alive until it was collected.
 */
class SharedHttpClientsTest {
    @Test
    void aBridgesSignInMadeOnEveryAskBuildsNoClient() {
        var _ = new BridgeLogin("http://127.0.0.1:1/_matrix/provision", "t", "@me:s"); // the first may build the shared one
        long selectors = selectors();
        for (int i = 0; i < 3; i++) {
            var _ = new BridgeLogin("http://127.0.0.1:1/_matrix/provision", "t", "@me:s");
        }
        assertEquals(selectors, selectors(), "no client's selector thread more");
    }

    @Test
    void theMatrixClientAndTheLinkInspectorShareTheirs() {
        var _ = new MatrixClient("http://127.0.0.1:1", "t");
        var _ = new LinkInspector();
        long selectors = selectors();
        var _ = new MatrixClient("http://127.0.0.1:1", "t");
        var _ = new MatrixClient("http://127.0.0.1:2", "t");
        var _ = new LinkInspector();
        var _ = new LinkInspector();
        assertEquals(selectors, selectors(), "no client's selector thread more");
    }

    /** Each {@code HttpClient} starts its selector thread as it's built, and it lives as long as the client. */
    private static long selectors() {
        return Thread.getAllStackTraces().keySet().stream().filter(t -> t.getName().endsWith("-SelectorManager")).count();
    }
}
