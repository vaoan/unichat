package app.unichat.support;

import org.jspecify.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Listeners on something that outlives what they tell (a session's part heard by the core's singletons, by the places
 * every session shares, or by the media library of the data folder): each holds that part weakly, so being listened to
 * never keeps a session alive. Once the part is gone, the next call takes the listener away from where it was.
 *
 * <p>{@code heard} and {@code leave} must not hold the part themselves (a method reference to the part's class, not to
 * the part; where it listens, not a field of the part's), or the part is held again. The part keeps the listener (one
 * instance: what was added is what's removed).
 */
public final class WeakListener {
    private WeakListener() {}

    /** What a listener told one thing does with its part. */
    @FunctionalInterface
    public interface ToldOne<T, A extends @Nullable Object> {
        void told(T part, A a);
    }

    /** What a listener told two things does with its part. */
    @FunctionalInterface
    public interface ToldTwo<T, A extends @Nullable Object, B extends @Nullable Object> {
        void told(T part, A a, B b);
    }

    /** Tells {@code part} through {@code heard} while it lives; once it's gone, {@code leave} takes this listener away. */
    public static <T> Runnable of(T part, Consumer<T> heard, Consumer<Runnable> leave) {
        Held<T> p = new Held<>(part);
        return new Runnable() {
            @Override public void run() { p.tell(heard, () -> leave.accept(this)); }
        };
    }

    /** The same, for a listener told one thing. */
    public static <T, A extends @Nullable Object> Consumer<A> one(T part, ToldOne<T, A> heard, Consumer<Consumer<A>> leave) {
        Held<T> p = new Held<>(part);
        return new Consumer<>() {
            @Override public void accept(A a) { p.tell(t -> heard.told(t, a), () -> leave.accept(this)); }
        };
    }

    /** The same, for a listener told two things. */
    public static <T, A extends @Nullable Object, B extends @Nullable Object> BiConsumer<A, B> two(T part, ToldTwo<T, A, B> heard,
                                                                                                    Consumer<BiConsumer<A, B>> leave) {
        Held<T> p = new Held<>(part);
        return new BiConsumer<>() {
            @Override public void accept(A a, B b) { p.tell(t -> heard.told(t, a, b), () -> leave.accept(this)); }
        };
    }

    /**
     * A part, held weakly: told while it lives, or the listener leaves. For a listener of several kinds at once (one
     * object heard as a place listener, a gone one…), which the forms above don't build.
     */
    public static final class Held<T> {
        private final WeakReference<T> of;

        public Held(T part) { this.of = new WeakReference<>(part); }

        /** {@code heard} told the part if it lives; {@code leave} run if it's gone. */
        public void tell(Consumer<T> heard, Runnable leave) {
            T t = of.get();
            if (t == null) leave.run();
            else heard.accept(t);
        }
    }
}
