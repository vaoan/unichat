package app.unichat.server;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Go bridges collect garbage sooner (GOGC, GOMEMLIMIT); the homeserver (Rust) is never given them. */
class BridgeEnvTest {
    @Test
    void aGoBridgeCollectsSoonerWithASoftLimit() {
        assertEquals(java.util.Map.of("GOGC", "50", "GOMEMLIMIT", "96MiB"), BridgeEnv.forService("telegram"));
        assertEquals("256MiB", BridgeEnv.forService("discord").get("GOMEMLIMIT"));
    }

    @Test
    void everyBridgeIsGivenIt() {
        for (String b : new String[] {"whatsapp", "telegram", "signal", "instagram", "facebook", "discord", "slack", "gmessages", "twitter", "linkedin"}) {
            assertTrue(BridgeEnv.forService(b).containsKey("GOGC"), b);
        }
    }

    @Test
    void theHomeserverGetsNoneOfGosButItsAllocatorGivesBackSooner() {
        // tuwunel's jemalloc (prefixed: its variable is _RJEM_MALLOC_CONF) kept an arena per CPU and freed pages for 16 s
        // and 144 s: 74 MB of a test server's 186, 38 MB with two arenas and pages given back within a second.
        assertEquals(java.util.Map.of("_RJEM_MALLOC_CONF", "narenas:2,percpu_arena:disabled,dirty_decay_ms:1000,muzzy_decay_ms:0"),
                BridgeEnv.forService("tuwunel"));
        assertTrue(BridgeEnv.forService("tuwunel").get("_RJEM_MALLOC_CONF").indexOf("background_thread") < 0,
                "jemalloc aborts at start with background_thread on macOS (\"supports pthread only\")");
    }
}
