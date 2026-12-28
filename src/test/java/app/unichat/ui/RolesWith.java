package app.unichat.ui;

import app.unichat.api.WindowRoles;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** A window's roles with one of them changed by a test: to see that the window draws what the core gives, and tells it what was done. */
public final class RolesWith {
    private RolesWith() {}

    /** What a role answers a call: {@code real} is the core's answer, asked only if wanted. */
    @FunctionalInterface
    public interface Answer {
        @SuppressFBWarnings(value = "THROWS_METHOD_THROWS_CLAUSE_THROWABLE", justification = "a proxy call throws whatever the role method throws, as InvocationHandler does")
        @Nullable Object answer(Method method, @Nullable Object[] args, Real real) throws Throwable;
    }

    /** The core's own answer to the call. */
    @FunctionalInterface
    public interface Real {
        @SuppressFBWarnings(value = "THROWS_METHOD_THROWS_CLAUSE_THROWABLE", justification = "the role method own exception, as it threw it")
        @Nullable Object call() throws Throwable;
    }

    /** {@code real}, every call answered by {@code answer} (which may ask {@code real}). */
    public static <T> T around(Class<T> type, T real, Answer answer) {
        Object p = Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {type}, (proxy, m, args) ->
                answer.answer(m, args, () -> {
                    try {
                        return m.invoke(real, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
        return type.cast(p);
    }

    /** {@code roles} with its role of {@code type} replaced by {@code part}. */
    public static <T> WindowRoles with(WindowRoles roles, Class<T> type, T part) throws ReflectiveOperationException {
        var parts = WindowRoles.class.getRecordComponents();
        Object[] values = new Object[parts.length];
        Class<?>[] types = new Class<?>[parts.length];
        for (int i = 0; i < parts.length; i++) {
            types[i] = parts[i].getType();
            values[i] = parts[i].getType() == type ? part : parts[i].getAccessor().invoke(roles);
        }
        return WindowRoles.class.getDeclaredConstructor(types).newInstance(values);
    }
}
