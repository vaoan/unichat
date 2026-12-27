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
    private NoTimeline() {}

    public static Timeline of() {
        return with(Map.of());
    }

    /** The same, but for the methods named in {@code answers}, each answering from its arguments. */
    public static Timeline with(Map<String, Function<Object[], Object>> answers) {
        return (Timeline) Proxy.newProxyInstance(Timeline.class.getClassLoader(), new Class<?>[] {Timeline.class}, (proxy, m, args) -> {
            Function<Object[], Object> answer = answers.get(m.getName());
            if (answer != null) return answer.apply(args);
            Class<?> r = m.getReturnType();
            if (m.getName().equals("toString")) return "NoTimeline";
            if (r == List.class) return List.of();
            if (r == Set.class) return Set.of();
            if (r == CompletableFuture.class) return CompletableFuture.completedFuture(null);
            if (r == Timeline.SharedView.class) return new Timeline.SharedView(List.of());
            if (r == Timeline.OlderView.class) return new Timeline.OlderView(false, false, "");
            if (r == Timeline.Hover.class) return new Timeline.Hover(false, List.of(), false, false);
            if (r == boolean.class) return false;
            return null;
        });
    }
}
