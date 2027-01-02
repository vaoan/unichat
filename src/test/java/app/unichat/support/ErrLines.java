package app.unichat.support;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * What this program says on stderr (its log, in the app) while a test holds it, line by line, still written where it
 * went before; closing puts stderr back. A test waits for a line with {@link #awaitLine}, never for a time.
 */
public final class ErrLines implements AutoCloseable {
    private final PrintStream before;
    private final List<String> all = new CopyOnWriteArrayList<>();
    private final BlockingQueue<String> coming = new LinkedBlockingQueue<>();

    public ErrLines() {
        before = System.err;
        System.setErr(new PrintStream(new Splitter(), true, StandardCharsets.UTF_8));
    }

    /** Every line said so far. */
    public List<String> lines() { return List.copyOf(all); }

    /** Waits for a line that contains {@code part} (said before or from now on), and gives it. */
    public String awaitLine(String part) throws InterruptedException {
        for (String l : all) if (l.contains(part)) return l;
        while (true) {
            String l = coming.take();
            if (l.contains(part)) return l;
        }
    }

    /** How many lines said so far contain {@code part}. */
    public long count(String part) { return all.stream().filter(l -> l.contains(part)).count(); }

    @Override
    public void close() {
        System.setErr(before);
    }

    /** Cuts what's written into lines, each also written where stderr went before. */
    private final class Splitter extends OutputStream {
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        @Override
        public synchronized void write(int b) {
            before.write(b);
            if (b == '\n') {
                String l = line.toString(StandardCharsets.UTF_8);
                line.reset();
                all.add(l);
                coming.add(l);
            } else if (b != '\r') {
                line.write(b);
            }
        }

        @Override
        public synchronized void write(byte[] b, int off, int len) {
            for (int i = off; i < off + len; i++) write(b[i]);
        }

        @Override
        public void flush() {
            before.flush();
        }
    }
}
