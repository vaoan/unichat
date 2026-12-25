package app.unichat.support;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Background threads that never keep the app from exiting. */
public final class Threads {
    /** How long a worker of {@link #one} or {@link #oneTimer} waits for more work before its thread ends. */
    private static final long IDLE_SECONDS = 2; // a new thread costs little; hundreds held idle reach the process's limit

    private Threads() {}

    public static ThreadFactory daemon(String name) {
        return r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        };
    }

    /**
     * One worker doing its work in order, whose thread ends when it has had none for a while: an object left without
     * being stopped holds no thread (a process can only have so many: 2048 on macOS).
     */
    public static ExecutorService one(String name) {
        ThreadPoolExecutor e = new ThreadPoolExecutor(1, 1, IDLE_SECONDS, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), daemon(name));
        e.allowCoreThreadTimeOut(true);
        return e;
    }

    /** The same for work at a later time: its thread ends once nothing is due or waiting. */
    public static ScheduledExecutorService oneTimer(String name) {
        ScheduledThreadPoolExecutor e = new ScheduledThreadPoolExecutor(1, daemon(name));
        e.setKeepAliveTime(IDLE_SECONDS, TimeUnit.SECONDS);
        e.allowCoreThreadTimeOut(true);
        e.setRemoveOnCancelPolicy(true);
        return e;
    }
}
