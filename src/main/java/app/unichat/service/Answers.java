package app.unichat.service;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * What each service answers for one of a window's hooks ({@link Savings}, {@link FileSendings}): the app's function for
 * most, and an answer of its own for the service a window alone holds (its proxy of the core's), given back when that
 * window closes, so nothing keeps a closed window's service.
 */
final class Answers<K, V> {
    private volatile Function<K, V> of;
    /** By identity: a window's proxy is its own service, whatever it answers to equals. */
    private final Map<K, V> own = Collections.synchronizedMap(new IdentityHashMap<>());

    Answers(Function<K, V> of) { this.of = of; }

    V of(K k) {
        V v = own.get(k);
        return v != null ? v : of.apply(k);
    }

    void use(Function<K, V> f) { of = f; }

    Function<K, V> current() { return of; }

    /** {@code k} answers {@code v} until the call this gives back is made, once its window closes. */
    Runnable answer(K k, V v) {
        own.put(k, v);
        return () -> own.remove(k, v);
    }
}
