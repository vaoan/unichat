package app.unichat.service;

import java.util.function.Function;

/** Each chat service's {@link FileSending}: the session's queue, which the core's window roles send files to (a test may set another). */
public final class FileSendings {
    private static final Answers<ChatMessaging, FileSending> ANSWERS = new Answers<>(FileSendings::queueOf);

    private FileSendings() {}

    /** Where a window sends {@code svc}'s files. */
    public static FileSending of(ChatMessaging svc) { return ANSWERS.of(svc); }

    /** The core's own: the session's queue as it is when the files come (one the session started, or one in memory). */
    public static FileSending queueOf(ChatMessaging svc) {
        return new QueueSending(svc);
    }

    public static void use(Function<ChatMessaging, FileSending> f) { ANSWERS.use(f); }

    /** What it answers now, for a test that puts it back. */
    public static Function<ChatMessaging, FileSending> current() { return ANSWERS.current(); }
}
