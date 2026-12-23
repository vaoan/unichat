package app.unichat.wire;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializable;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.jsontype.TypeSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * However many calls arrive at once, the core builds their answers a few at a time and writes them a slice at a time:
 * what it holds doesn't grow with the calls (a burst of changes at start had dozens of 6.5 MB chat lists answered at
 * once; {@link WireMemoryTest} measures it).
 */
class WireAnsweringTest {
    /** What the role answers; its answer counts how many are being built when it is. */
    @FunctionalInterface
    interface Scale {
        Weight weigh();
    }

    /** An answer that, while it's being built, waits at {@link #GATE}. */
    record Weight(int grams) implements JsonSerializable {
        @Override
        public void serialize(JsonGenerator gen, SerializerProvider serializers) throws IOException {
            GATE.pass();
            gen.writeStartObject();
            gen.writeNumberField("grams", grams);
            gen.writeEndObject();
        }

        @Override
        public void serializeWithType(JsonGenerator gen, SerializerProvider serializers, TypeSerializer typeSer) throws IOException {
            serialize(gen, serializers);
        }
    }

    /** Answers being built now, the most at once, and the way on once the test has seen them. */
    static final class Gate {
        final AtomicInteger inside = new AtomicInteger();
        final AtomicInteger most = new AtomicInteger();
        final CountDownLatch open = new CountDownLatch(1);

        void pass() throws IOException {
            most.accumulateAndGet(inside.incrementAndGet(), Math::max);
            try {
                open.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            } finally {
                inside.decrementAndGet();
            }
        }
    }

    /** Where the one test that builds a {@link Weight} holds it. */
    static final Gate GATE = new Gate();

    @TempDir Path dir;

    @Test
    void manyCallsAtOnceHaveTheirAnswersBuiltAFewAtATimeAndAllAreAnswered() throws Exception {
        int calls = 8;
        Gate gate = GATE;
        WireServer.Limits limits = WireServer.Limits.DEFAULT.withAnswering(2);
        try (WireServer s = WireServer.start(Map.of("scale", new WireServer.Role(Scale.class, (Scale) () -> new Weight(7))), 0, limits, dir);
             WireClient c = WireClient.connect(s.address(), s.token());
             ExecutorService windows = Executors.newVirtualThreadPerTaskExecutor()) {
            Scale scale = c.role("scale", Scale.class);
            List<Future<Weight>> asked = new ArrayList<>();
            try {
                for (int i = 0; i < calls; i++) asked.add(windows.submit(scale::weigh));
                // Every call is in: its answer being built, or waiting for its turn (or, without turns, all being built);
                // a call that ends before (it failed) ends the wait and says why.
                int turns = limits.answering();
                while (gate.inside.get() < calls && (gate.inside.get() < turns || s.waitingToAnswer() < calls - turns)
                        && asked.stream().noneMatch(Future::isDone)) {
                    Thread.onSpinWait();
                }
                for (Future<Weight> a : asked) if (a.isDone()) fail("a call ended before its turn: " + a.get());
                assertEquals(turns, gate.inside.get(), "answers built at once");
            } finally {
                gate.open.countDown();
            }
            for (Future<Weight> a : asked) assertEquals(7, a.get().grams());
            assertEquals(limits.answering(), gate.most.get(), "never more at once");
        }
    }

    /** Stopped while it waits for its turn (the core closing), work isn't done, and the stop isn't forgotten. */
    @Test
    void workStoppedWhileWaitingIsNotDoneAndTheStopIsKept() throws Exception {
        Turns one = new Turns(1);
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger ran = new AtomicInteger();
        try (ExecutorService other = Executors.newVirtualThreadPerTaskExecutor()) {
            Future<String> holder = other.submit(() -> one.take(() -> {
                holding.countDown();
                try {
                    done.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw (java.io.InterruptedIOException) new java.io.InterruptedIOException("stopped").initCause(e);
                }
                return "held";
            }));
            holding.await();
            try {
                Thread.currentThread().interrupt();
                assertThrows(java.io.InterruptedIOException.class, () -> one.take(ran::incrementAndGet));
                assertTrue(Thread.interrupted(), "still interrupted");
                assertEquals(0, ran.get(), "the work wasn't done");
            } finally {
                Thread.interrupted(); // whatever happened, the test's thread goes on uninterrupted
                done.countDown(); // and the turn held is let go, or the executor waits for it for good
            }
            assertEquals("held", holder.get());
        }
        assertEquals(1, (int) one.take(ran::incrementAndGet), "and the turn was given back");
    }

    /** The JDK's server grows a connection's buffer to twice the biggest write, for the connection's life. */
    @Test
    void whatIsWrittenGoesASliceAtATime() throws IOException {
        List<Integer> writes = new ArrayList<>();
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override
            public synchronized void write(byte[] b, int off, int len) {
                writes.add(len);
                super.write(b, off, len);
            }
        };
        byte[] answer = new byte[3 * SlicedWrites.SLICE + 5];
        for (int i = 0; i < answer.length; i++) answer[i] = (byte) i;
        SlicedWrites.write(out, answer);
        assertEquals(List.of(SlicedWrites.SLICE, SlicedWrites.SLICE, SlicedWrites.SLICE, 5), writes);
        assertTrue(java.util.Arrays.equals(answer, out.toByteArray()), "all of it, in order");
    }
}
