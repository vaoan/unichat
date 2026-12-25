package app.unichat;

import app.unichat.autosave.AutoSave;
import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Services made and stopped, or made and dropped without being stopped (a test that forgets, a window gone), leave no
 * thread of theirs behind: the process can have only 2048 (macOS), and the suite died at that limit.
 */
class ServiceThreadsTest {
    private static final Set<String> THEIRS = Set.of("mock-chat", "autosave", "autosave-texts");
    private static final int SERVICES = 24;

    @Test
    void servicesStoppedOrDroppedLeaveTheThreadCountFlat() throws Exception {
        Map<String, Long> before = theirs();
        for (int i = 0; i < SERVICES; i++) {
            MockChatService s = new MockChatService();
            s.skipDemoPauses();
            s.start();
            var _ = AutoSave.of(s); // listening, with its workers, as a session starts it
            s.sendText(s.chats().getFirst().id(), "hola " + i, null).get(); // work for each of them
            if (i % 2 == 0) s.stop(); // half stopped, half dropped
        }
        assertTrue(theirs().values().stream().mapToLong(Long::longValue).sum() > 0, "the services had threads of their own");
        // Their threads end once nothing holds the services and their workers have had no work for a while.
        // Until JUnit's limit, which interrupts it: a loop that didn't look would outlive it, holding the build.
        while (!flat(before)) {
            if (Thread.interrupted()) throw new InterruptedException("their threads never ended: " + theirs() + ", before " + before);
            var _ = Collected.gone(new java.lang.ref.WeakReference<>(new Object()));
            Thread.onSpinWait();
        }
    }

    private static boolean flat(Map<String, Long> before) {
        Map<String, Long> now = theirs();
        return THEIRS.stream().allMatch(n -> now.getOrDefault(n, 0L) <= before.getOrDefault(n, 0L));
    }

    private static Map<String, Long> theirs() {
        return Thread.getAllStackTraces().keySet().stream().filter(Thread::isAlive).map(Thread::getName).filter(THEIRS::contains)
                .collect(Collectors.groupingBy(n -> n, Collectors.counting()));
    }
}
