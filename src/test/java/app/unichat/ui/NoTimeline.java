package app.unichat.ui;

import app.unichat.api.Timeline;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/** A core with no open chat, for a control tested alone: every list empty, every answer none, nothing done. */
public final class NoTimeline {
    /** What each kind of answer is when there's nothing: by the type a method answers. */
    private static final Map<Class<?>, Object> NOTHING = Map.of(
            List.class, List.of(),
            Set.class, Set.of(),
            Timeline.SharedView.class, new Timeline.SharedView(List.of()),
            Timeline.OlderView.class, new Timeline.OlderView(false, false, ""),
            Timeline.Hover.class, new Timeline.Hover(false, List.of(), false, false),
            boolean.class, false);

    private NoTimeline() {}

    public static Timeline of() {
        return with(Map.of());
    }

    /** The same, but for the methods named in {@code answers}, each answering from its arguments. */
    public static Timeline with(Map<String, Function<Object[], Object>> answers) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        return (Timeline) Proxy.newProxyInstance(loader, new Class<?>[] {Timeline.class}, (proxy, m, args) -> {
            Function<Object[], Object> answer = answers.get(m.getName());
            if (answer != null) return answer.apply(args);
            if ("toString".equals(m.getName())) return "NoTimeline";
            if (m.getReturnType() == CompletableFuture.class) return CompletableFuture.completedFuture(null);
            return NOTHING.get(m.getReturnType());
        });
    }
}
