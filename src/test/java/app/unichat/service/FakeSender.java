package app.unichat.service;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.DoubleConsumer;

/** The upload queue's service, for its tests: records each send and leaves it pending until the test finishes it. */
final class FakeSender {
    final List<UploadQueue.Upload> calls = new CopyOnWriteArrayList<>();
    final List<CompletableFuture<Void>> futures = new CopyOnWriteArrayList<>();
    final List<DoubleConsumer> progress = new CopyOnWriteArrayList<>();

    /** Kept: the queue holds its service only weakly, so a proxy no one else held could go at any collection. */
    private @Nullable ChatMessaging messaging;

    ChatMessaging messaging() {
        if (messaging == null) messaging = proxy();
        return messaging;
    }

    private ChatMessaging proxy() {
        return (ChatMessaging) java.lang.reflect.Proxy.newProxyInstance(ChatMessaging.class.getClassLoader(), // NOPMD: UseProperClassLoader, the proxy is made where its interface was loaded
                new Class<?>[]{ChatMessaging.class}, (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> "fake sender";
                        };
                    }
                    // The queue sends again itself: through sendQueuedFile, so the service doesn't too (twice).
                    if (!method.getName().equals("sendQueuedFile") || args.length != 5) throw new UnsupportedOperationException(method.getName());
                    calls.add(new UploadQueue.Upload((String) args[0], (Path) args[1], (String) args[2], (SendAs) args[3]));
                    progress.add((DoubleConsumer) args[4]);
                    CompletableFuture<Void> f = new CompletableFuture<>();
                    futures.add(f);
                    return f;
                });
    }
}
