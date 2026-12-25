package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * A bridge's own sign-in that answers as the test scripts it, and records what it was asked. Its {@link #await} waits
 * for the test to {@link #release} the next step, or for the login to be cancelled (as the bridge's own wait ends then).
 */
public class ScriptedBridgeSignIn implements BridgeSignIn {
    public volatile List<Flow> flows = List.of();
    /** Thrown by {@link #flows} instead, when set. */
    public volatile @Nullable IOException flowsFail;
    /** The first step of each flow, by its id; a flow missing here is refused as the bridge would. */
    public final Map<String, Step> starts = new ConcurrentHashMap<>();
    /** Thrown by {@link #start} instead, when set. */
    public volatile @Nullable IOException startFail;
    /** What each submit answers, in order: a step or an exception. */
    public final BlockingQueue<Object> afterSubmit = new LinkedBlockingQueue<>();
    /** What {@link #await} gets once the login is cancelled. */
    private static final Object CANCELLED = new Object();
    private final BlockingQueue<Object> afterAwait = new LinkedBlockingQueue<>();
    /** Run as the next {@link #await} starts ({@link #onNextAwait}). */
    private volatile @Nullable Runnable onAwait;

    /** Runs {@code r} as the next {@link #await} starts, as the bridge waits (the person leaving then), once. */
    public void onNextAwait(Runnable r) { onAwait = r; }
    private final List<String> started = new CopyOnWriteArrayList<>();
    private final List<Step> cancelled = new CopyOnWriteArrayList<>();
    private final List<Map<String, String>> submitted = new CopyOnWriteArrayList<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();

    /** The flows started, in order. */
    public List<String> started() { return List.copyOf(started); }

    /** The steps cancelled, in order. */
    public List<Step> cancelled() { return List.copyOf(cancelled); }

    /** The values of each submit, in order. */
    public List<Map<String, String>> submitted() { return List.copyOf(submitted); }

    /** How many times the flows were asked for. */
    public int flowsAsked() { return (int) asked.stream().filter("flows"::equals).count(); }

    /** The step an {@link #await} waiting now (or the next) answers. */
    public void release(Step next) { afterAwait.add(next); }

    @Override public List<Account> accounts() { return List.of(); }

    @Override
    public List<Flow> flows() throws IOException {
        asked.add("flows");
        IOException fail = flowsFail;
        if (fail != null) throw fail;
        return flows;
    }

    @Override
    public Step start(String flowId) throws IOException {
        started.add(flowId);
        IOException fail = startFail;
        if (fail != null) throw fail;
        Step s = starts.get(flowId);
        if (s == null) throw new BridgeLoginException("M_NOT_FOUND", "No such flow");
        return s;
    }

    @Override
    public Step submit(Step step, Map<String, String> values) throws IOException {
        submitted.add(Map.copyOf(values));
        Object next = afterSubmit.poll();
        if (next instanceof IOException e) throw e;
        if (next instanceof Step s) return s;
        throw new BridgeLoginException("M_UNKNOWN", "Nothing scripted");
    }

    @Override
    public Step await(Step step) throws IOException, InterruptedException {
        Runnable r = onAwait;
        onAwait = null;
        if (r != null) r.run();
        if (afterAwait.take() instanceof Step next) return next;
        throw new IOException("Login cancelled");
    }

    @Override
    public void cancel(Step step) {
        cancelled.add(step);
        afterAwait.add(CANCELLED); // a wait in progress ends, as the bridge's does
    }

    /** A step of {@code type} with {@code id}, these fields, and what it shows. */
    public static Step step(String type, String id, List<Field> fields, @Nullable Display display, @Nullable CookieParams cookies) {
        return new Step("login-1", type, id, "", fields, display, cookies, null);
    }

    /** The step that ends a login. */
    public static Step complete() {
        return new Step("login-1", "complete", "fi.mau.login.complete", "", List.of(), null, null, "user-1");
    }
}
