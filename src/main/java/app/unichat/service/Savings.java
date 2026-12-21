package app.unichat.service;

import java.util.function.Function;

/** Each chat service's {@link Saving}, as the app sets it ({@link Saving#NONE} until then, and in tests). */
public final class Savings {
    private static volatile Function<ChatService, Saving> of = svc -> Saving.NONE;

    private Savings() {}

    public static Saving of(ChatService svc) { return of.apply(svc); }

    public static void use(Function<ChatService, Saving> f) { of = f; }

    /** What it answers now: for a window that answers its own service and leaves the rest as they were. */
    public static Function<ChatService, Saving> current() { return of; }
}
