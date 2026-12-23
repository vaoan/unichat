package app.unichat.service;

import app.unichat.api.BridgeSignIn;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** A bridge's own sign-in that answers as the test scripts it, and records what it was asked. */
public class ScriptedBridgeSignIn implements BridgeSignIn {
    public volatile List<Flow> flows = List.of();
    /** The first step of each flow, by its id. */
    public final Map<String, Step> starts = new ConcurrentHashMap<>();
    private final List<String> started = new CopyOnWriteArrayList<>();
    private final List<Step> cancelled = new CopyOnWriteArrayList<>();

    /** The flows started, in order. */
    public List<String> started() { return List.copyOf(started); }

    /** The steps cancelled, in order. */
    public List<Step> cancelled() { return List.copyOf(cancelled); }

    @Override public List<Account> accounts() { return List.of(); }

    @Override public List<Flow> flows() { return flows; }

    @Override
    public Step start(String flowId) throws IOException {
        started.add(flowId);
        Step s = starts.get(flowId);
        if (s == null) throw new BridgeLoginException("M_NOT_FOUND", "No such flow");
        return s;
    }

    @Override
    public Step submit(Step step, Map<String, String> values) throws IOException {
        throw new BridgeLoginException("M_UNKNOWN", "Nothing scripted");
    }

    @Override
    public Step await(Step step) throws IOException {
        throw new BridgeLoginException("M_UNKNOWN", "Nothing scripted");
    }

    @Override public void cancel(Step step) { cancelled.add(step); }
}
