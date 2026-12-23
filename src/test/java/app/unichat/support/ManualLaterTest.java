package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The tests' clock for the core's timers: a job runs once its time has come, and one cancelled never does. */
class ManualLaterTest {
    @Test
    void aJobRunsWhenItsTimeHasComeAndACancelledOneNever() {
        ManualLater later = new ManualLater();
        List<String> ran = new ArrayList<>();
        later.after(300, () -> ran.add("300"));
        later.after(100, () -> ran.add("100"));
        Runnable cancel = later.after(200, () -> ran.add("cancelled"));
        assertEquals(3, later.pending());
        later.runDue(99);
        assertEquals(List.of(), ran, "nothing yet");
        cancel.run();
        later.runDue(1);
        assertEquals(List.of("100"), ran);
        later.runDue(1000);
        assertEquals(List.of("100", "300"), ran, "the cancelled one never");
        assertEquals(0, later.pending());
        later.after(5000, () -> ran.add("5000"));
        later.runAll();
        assertEquals(List.of("100", "300", "5000"), ran);
    }
}
