package app.unichat.service;

import java.util.function.Function;

/** Each chat service's {@link Saving}, as the app sets it ({@link Saving#NONE} until then, and in tests). */
public final class Savings {
    private static final Answers<ChatService, Saving> ANSWERS = new Answers<>(svc -> Saving.NONE);

    private Savings() {}

    public static Saving of(ChatService svc) { return ANSWERS.of(svc); }

    public static void use(Function<ChatService, Saving> f) { ANSWERS.use(f); }

    /** What it answers now, for a test that puts it back. */
    public static Function<ChatService, Saving> current() { return ANSWERS.current(); }

    /** A window alone: {@code svc} (its proxy of the core's) saves through {@code s} until the call given back is made. */
    public static Runnable answer(ChatService svc, Saving s) { return ANSWERS.answer(svc, s); }
}
