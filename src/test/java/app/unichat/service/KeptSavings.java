package app.unichat.service;

import org.jspecify.annotations.Nullable;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/** What chats save, as a test sets it: the base folder and what was asked of it; the rest saves nothing. */
public final class KeptSavings {
    private volatile Path base;
    private volatile boolean chosen;
    private volatile CompletableFuture<Integer> moving = CompletableFuture.completedFuture(0);
    private final List<@Nullable Path> asked = new CopyOnWriteArrayList<>();

    public KeptSavings(Path base) { this.base = base; }

    /** The folders asked for, in order (null: back to the default). */
    public List<@Nullable Path> asked() { return java.util.Collections.unmodifiableList(new java.util.ArrayList<>(asked)); }

    /** What the next moves answer. */
    public void moving(CompletableFuture<Integer> m) { moving = m; }

    public Saving saving() {
        return (Saving) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {Saving.class}, (p, m, args) -> {
            switch (m.getName()) {
                case "baseFolder" -> { return base; }
                case "baseChosen" -> { return chosen; }
                case "setBase" -> {
                    Path to = (Path) args[0];
                    asked.add(to);
                    chosen = to != null;
                    if (to != null) base = to;
                    return moving;
                }
                default -> {
                    try {
                        return m.invoke(Saving.NONE, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }
            }
        });
    }
}
