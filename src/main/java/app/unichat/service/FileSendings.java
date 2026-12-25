package app.unichat.service;

import java.util.function.Function;

/** Each chat service's {@link FileSending}: the core's own queue in one program, the core's through the wire in a window alone. */
public final class FileSendings {
    private static volatile Function<ChatMessaging, FileSending> of = FileSendings::queueOf;

    private FileSendings() {}

    /** Where a window sends {@code svc}'s files. */
    public static FileSending of(ChatMessaging svc) { return of.apply(svc); }

    /** The core's own: the session's queue as it is when the files come (one the session started, or one in memory). */
    public static FileSending queueOf(ChatMessaging svc) {
        return uploads -> UploadQueue.of(svc).addAll(uploads);
    }

    public static void use(Function<ChatMessaging, FileSending> f) { of = f; }

    /** What it answers now: for a window that answers its own service and leaves the rest as they were. */
    public static Function<ChatMessaging, FileSending> current() { return of; }
}
