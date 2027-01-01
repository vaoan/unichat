package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import app.unichat.ui.LeftoverWindows;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.AfterTestExecutionCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.BeforeTestExecutionCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestTemplateInvocationContext;
import org.junit.jupiter.api.extension.TestTemplateInvocationContextProvider;
import org.opentest4j.TestAbortedException;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * A test (in place of {@code @Test}) that needs JavaFX's player to play the good clips it makes. On Windows that player
 * fails one now and then (ERROR_MEDIA_INVALID, or never ready; about 1 in 10 on CI's runner, whatever the FX thread's
 * COM apartment; the next player of the same file plays it, which {@link PlayerTries} counts on). A run in which it
 * failed one tells nothing of the test's own: its waits end there and then, and it runs again from its
 * {@code @BeforeEach}, {@link #TRIES} times at most, once the platform plays again ({@link PlatformPlays}). Anything else fails it as ever, and a run that passes passes.
 * Each such test says {@code @TestTemplate} too, as JUnit's own: PMD knows a test by it, not through this.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@TestTemplate
@ExtendWith(GoodClipsPlay.Tries.class)
@interface GoodClipsPlay {
    /** Its failures come in runs (CI: three in a row once in ~70 runs), so five. */
    int TRIES = 5;

    /**
     * Whether what's tested makes its players again itself when one fails ({@link PlayerTries}: a clip in the chat, the
     * viewer): a failure then ends no wait, the app gets past it, and only a run that failed anyway with one in it runs
     * again (ending its waits at once, five runs in a cluster of failures all failed on CI). Otherwise a failure ends
     * the run's waits there and then: a player of the test's own never plays after one. One that, once the app's player
     * plays, holds it to test it ({@link Tries#holding}) has its waits ended by a failure from then on; and any has them
     * ended when the app gives up on a clip ({@link PlayerTries#whenFallingBack}: a copy or the file in place of the
     * clip a test waits on) in a run the platform failed one in (Windows said MEDIA_UNSUPPORTED of a good clip now and
     * then: copied at once).
     */
    boolean appTriesAgain() default false;

    /**
     * Why a run's waits ended: the platform's player failed one of its clips. Thrown by a test's helper that saw it
     * itself (a finished player {@link TestClips#pause} can't pause), it spoils the run as a failure heard does.
     */
    final class PlatformFailed extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final String why;

        PlatformFailed(String why) {
            super("JavaFX's player failed a good clip: " + why);
            this.why = why;
        }

        /** What the platform did. */
        String why() { return why; }
    }

    /** Runs the test again while the platform spoils its runs; hears that through {@link MediaPlayers#whenFailing}. */
    final class Tries implements TestTemplateInvocationContextProvider, BeforeEachCallback, BeforeTestExecutionCallback,
            AfterTestExecutionCallback, TestExecutionExceptionHandler {
        private static final ExtensionContext.Namespace NS = ExtensionContext.Namespace.create(Tries.class);
        /** Whether the test itself is making a player end early now ({@link #forced}): not the platform's failure. FX thread. */
        private static final java.util.concurrent.atomic.AtomicBoolean FORCING = new java.util.concurrent.atomic.AtomicBoolean();

        /** Failures the test itself brings about in this run ({@link #expect}): not the platform's. */
        private static final java.util.Set<String> EXPECTED = java.util.concurrent.ConcurrentHashMap.newKeySet();
        /** Whether the test holds the player the app made ({@link #holding}): one made in its place is none it tests. */
        private static volatile boolean holding;

        /**
         * The test holds the player playing now, the app's, to test it: a failure from now on ends the run's waits
         * (another player the app makes isn't the one held), one before didn't (the app got past it).
         */
        static void holding() {
            holding = true;
        }

        /** The test makes a player fail with {@code why} in this run (a stall it causes, say): not the platform's failure. */
        static void expect(String why) {
            EXPECTED.add(why);
        }

        /**
         * Runs {@code end} (a player's end or loop handler the test calls to make it end early), which isn't the
         * platform failing a clip. FX thread.
         */
        static void forced(Runnable end) {
            FORCING.set(true);
            try {
                end.run();
            } finally {
                FORCING.set(false);
            }
        }

        @Override public boolean supportsTestTemplate(ExtensionContext context) {
            return context.getTestMethod().map(m -> m.isAnnotationPresent(GoodClipsPlay.class)).orElse(false);
        }

        @Override public Stream<TestTemplateInvocationContext> provideTestTemplateInvocationContexts(ExtensionContext context) {
            ExtensionContext.Store store = context.getStore(NS);
            // Lazily: each next run is asked for once the last one has ended (JUnit runs them in turn).
            return Stream.iterate(1, i -> i + 1).limit(TRIES)
                    .takeWhile(i -> i == 1 || Boolean.TRUE.equals(store.get("spoiled", Boolean.class)))
                    .map(i -> new TestTemplateInvocationContext() {
                        @Override public String getDisplayName(int index) { return "try " + index; }
                    });
        }

        /**
         * A run after the first waits for the platform to play again ({@link PlatformPlays}) before the test's own
         * {@code @BeforeEach}: what that sets (StallsUiTest's own clock) would count the probe's players as the test's.
         */
        @Override public void beforeEach(ExtensionContext context) {
            if (template(context).getOrDefault("run", Integer.class, 0) > 0) PlatformPlays.again(); // a cluster of failures over first
        }

        @Override public void beforeTestExecution(ExtensionContext context) {
            ExtensionContext.Store template = template(context);
            AtomicReference<@Nullable String> why = new AtomicReference<>();
            template.put("spoiled", false);
            template.put("run", template.getOrDefault("run", Integer.class, 0) + 1);
            context.getStore(NS).put("why", why);
            EXPECTED.clear();
            holding = false;
            boolean appTriesAgain = app.unichat.Present.of(context.getRequiredTestMethod().getAnnotation(GoodClipsPlay.class)).appTriesAgain();
            AtomicReference<@Nullable String> spoils = new AtomicReference<>();
            MediaPlayers.whenFailing(w -> {
                if (FORCING.get() || EXPECTED.contains(w)) return;
                why.compareAndSet(null, w);
                if (!appTriesAgain || holding) spoils.compareAndSet(null, w);
            });
            PlayerTries.whenFallingBack(w -> {
                String failed = why.get();
                if (failed != null) spoils.compareAndSet(null, failed + ", and the app gave up on a clip");
            });
            FxWait.spoiledBy(() -> {
                String w = spoils.get();
                return w == null ? null : new PlatformFailed(w);
            });
        }

        /**
         * Before the test's {@code @AfterEach}: its letting go waits as ever, and for a run that stopped half-way, with
         * nothing it opened still showing (a viewer left open holds its player for good) and its players let go.
         */
        @Override public void afterTestExecution(ExtensionContext context) throws Exception {
            MediaPlayers.whenFailing(w -> { });
            PlayerTries.whenFallingBack(w -> { });
            FxWait.spoiledBy(() -> null);
            if (context.getExecutionException().isPresent()) {
                LeftoverWindows.closeLeftBy(context);
                FxWait.onFx(MediaPlayers::letGoEvery); // and what it opened itself (ready()) and never got to let go
            }
        }

        @Override public void handleTestExecutionException(ExtensionContext context, Throwable thrown) throws Throwable {
            @SuppressWarnings("unchecked") // the store holds what beforeTestExecution put there: an AtomicReference<String>
            AtomicReference<@Nullable String> why = context.getStore(NS).get("why", AtomicReference.class);
            int run = template(context).getOrDefault("run", Integer.class, 1);
            Throwable verdict = verdict(run, spoiledBy(why == null ? null : why.get(), thrown), thrown);
            if (verdict instanceof TestAbortedException) template(context).put("spoiled", true);
            throw verdict;
        }

        /**
         * What spoiled a run that threw {@code thrown}: the failure its players were {@code heard} saying, or one of the
         * platform's the test saw itself ({@link PlatformFailed}: a player that finished at once, which no failure
         * handler hears and GStreamer never pauses), or null (none: what it threw is the test's own).
         */
        static @Nullable String spoiledBy(@Nullable String heard, Throwable thrown) {
            if (heard != null) return heard;
            return thrown instanceof PlatformFailed seen ? seen.why() : null;
        }

        /**
         * What a run that threw {@code thrown} ends with: as it threw, unless the platform failed a clip in it
         * ({@code why}); then aborted (run again) until the last run, which fails saying so.
         */
        static Throwable verdict(int run, @Nullable String why, Throwable thrown) {
            if (why == null) return thrown;
            if (run < TRIES) return new TestAbortedException("JavaFX's player failed a good clip (" + why + "): run again", thrown);
            AssertionError e = new AssertionError("JavaFX's player failed a good clip in each of " + TRIES + " runs; the last: " + why);
            e.initCause(thrown);
            return e;
        }

        private static ExtensionContext.Store template(ExtensionContext context) {
            return context.getParent().orElseThrow().getStore(NS);
        }
    }
}
