package app.unichat;

import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;

import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * A test that ran out of JUnit's time says what every thread was doing then (registered for all, `META-INF/services`):
 * "timed out after 3 minutes" alone never said what the test waited for, nor what held it (CI's Windows UI job: the UI
 * thread held, every wait on it to the limit). JUnit's own thread dump on timeout needs a later JUnit than the build's.
 */
public final class TimeoutThreads implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler { // NOPMD: TestClassWithoutTestCases, a helper for tests, not one
    @Override
    public void handleTestExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw said(context.getDisplayName(), thrown);
    }

    @Override
    public void handleBeforeEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw said(context.getDisplayName(), thrown);
    }

    @Override
    public void handleAfterEachMethodExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
        throw said(context.getDisplayName(), thrown);
    }

    /** {@code thrown}, given back as it was, once every thread's stack is on stderr if it's JUnit's timeout. */
    static Throwable said(String test, Throwable thrown) {
        if (thrown instanceof TimeoutException) System.err.println(dump(test)); // NOPMD: SystemPrintln, the test run's own output is where it's read
        return thrown;
    }

    /** Every live thread's name, state and stack, as text. */
    static String dump(String test) {
        StringBuilder out = new StringBuilder("TimeoutThreads: every thread as ").append(test).append(" ran out of time\n");
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            Thread t = e.getKey();
            out.append('"').append(t.getName()).append("\" ").append(t.getState()).append('\n');
            for (StackTraceElement s : e.getValue()) out.append("\tat ").append(s).append('\n');
        }
        return out.toString();
    }
}
