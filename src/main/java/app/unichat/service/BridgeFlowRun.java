package app.unichat.service;

import app.unichat.api.BridgeCookies;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.CookieTxtResult;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * A bridge's own sign-in ({@link BridgeSignIn}), step by step: the bridge made ready, its ways in offered, each step
 * shown (a QR, a code, fields, cookies), each answer checked and sent, until it is done or fails. The bridge's calls
 * block, so they run on the core's work; one at a time, and an answer that arrives after the person moved on or left
 * is dropped. A refusal never repeats what the person typed: the bridge's own words have it hidden.
 */
final class BridgeFlowRun implements SignInRun {
    private final Network n;
    private final BridgeAccess access;
    private final Executor work;
    private final Consumer<SignIns.View> show;
    private final Runnable done;
    private final Runnable useBotChat;
    private final CookieSources cookies;
    private final ViewText text;
    /** Every value sent in this run, hidden wherever the bridge's words repeat it. */
    private final Set<String> typed = ConcurrentHashMap.newKeySet();
    private @Nullable BridgeSignIn api;
    private volatile BridgeSignIn.@Nullable Step current;
    private @Nullable String lastStepId;
    private int stepNumber;
    private List<BridgeSignIn.Flow> flows = List.of();
    private SignIns.View shown = SignIns.View.NONE;
    /** Which call's answer may still show: each new call, or leaving, makes the last one's stale. */
    private int turn;
    private boolean busy;
    private boolean embedOpen;
    private boolean cancelled;

    /**
     * @param done       the person pressed Done once signed in (after the bridge was told)
     * @param useBotChat the bridge asked for a step Unichat can't show: the bot's chat instead
     */
    BridgeFlowRun(Network n, BridgeAccess access, Executor work, Consumer<SignIns.View> show, Runnable done, Runnable useBotChat,
                  CookieSources cookies) {
        this.n = n;
        this.access = access;
        this.work = work;
        this.show = show;
        this.done = done;
        this.useBotChat = useBotChat;
        this.cookies = cookies;
        this.text = new ViewText(n);
    }

    @Override
    public void begin() {
        show(text.working(I18n.t("accounts.preparing", n.displayName())));
        later(() -> {
            access.prepareBridge(n);
            return java.util.Optional.ofNullable(access.bridgeLogin(n));
        }, made -> {
            if (made.isEmpty()) {
                failed(I18n.t("login.pane.failed", n.displayName()), null);
                return;
            }
            synchronized (this) {
                api = made.orElseThrow();
            }
            loadFlows();
        }, e -> failed(I18n.t("accounts.prepareFailed", n.displayName(), hide(Errors.shown(e))), null));
    }

    @Override
    public void choose(String id) {
        BridgeSignIn.Step step;
        synchronized (this) {
            if (cancelled || (busy && !"cancel".equals(id))) return;
            step = current;
        }
        BridgeSignIn.CookieParams params = step == null ? null : step.cookies();
        switch (id) {
            case "done" -> {
                if (step == null || !step.isComplete()) return;
                access.loginFinished(n);
                done.run();
            }
            case "retry" -> retry();
            case "botChat" -> useBotChat.run();
            case "chrome" -> {
                if (step != null && params != null) chrome(step, params);
            }
            case "cancel" -> cookies.stopChrome();
            case "here" -> {
                if (params == null) return;
                synchronized (this) {
                    embedOpen = true;
                }
                show(shownWith(cookies.embed(params)));
            }
            default -> {
                if (id.startsWith("flow:")) {
                    offered().stream().filter(f -> id.equals("flow:" + f.id())).findFirst().ifPresent(this::start);
                } else if (id.startsWith("session:") && step != null && params != null) {
                    Map<String, String> values = cookies.values(params, id);
                    if (values != null) send(step, values);
                }
            }
        }
    }

    @Override
    public void submit(Map<String, String> values) {
        BridgeSignIn.Step step;
        synchronized (this) {
            step = current;
            if (cancelled || busy || step == null || !"user_input".equals(step.type())) return;
        }
        Map<String, String> answers = new LinkedHashMap<>();
        for (BridgeSignIn.Field f : step.fields()) {
            String v = SignInFields.cleaned(f, values.getOrDefault(f.id(), ""));
            if (v.isEmpty() && f.optional()) continue;
            String why = SignInFields.invalid(f, v);
            if (why != null) {
                show(text.problem(shownNow(), why, f.id()));
                return;
            }
            answers.put(f.id(), v);
        }
        show(text.sending(shownNow(), I18n.t("login.pane.sending")));
        send(step, answers);
    }

    @Override
    public void useCookieFile(Path file) {
        BridgeSignIn.Step step = cookieStep();
        BridgeSignIn.CookieParams params = step == null ? null : step.cookies();
        if (step == null || params == null) return;
        show(text.sending(shownNow(), I18n.t("login.pane.connecting")));
        later(() -> cookies.read(params, file), r -> {
            CookieTxtResult.Kind kind = r.kind();
            if (kind == CookieTxtResult.Kind.OK && r.cookies() != null) {
                send(step, BridgeCookies.values(params, java.util.Objects.requireNonNull(r.cookies())));
            } else {
                showCookies(step, params, kind == CookieTxtResult.Kind.MISSING ? SignInTexts.missingMessage(n, r.missing())
                        : java.util.Objects.requireNonNullElse(r.message(), ""));
            }
        }, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
    }

    @Override
    public void captured(Map<String, String> values) {
        BridgeSignIn.Step step = cookieStep();
        synchronized (this) {
            if (step == null || !embedOpen) return; // nothing was opened to give these
            embedOpen = false;
        }
        show(text.working(I18n.t("login.pane.connecting")));
        send(step, values);
    }

    @Override
    public void cancel() {
        BridgeSignIn.Step step;
        BridgeSignIn signIn;
        synchronized (this) {
            cancelled = true;
            turn++;
            step = current;
            signIn = api;
        }
        cookies.cancel();
        if (step != null && signIn != null && !step.isComplete()) work.execute(() -> signIn.cancel(step));
    }

    private void retry() {
        boolean made;
        synchronized (this) {
            made = api != null;
        }
        if (made) loadFlows();
        else begin();
    }

    private void loadFlows() {
        BridgeSignIn signIn = signIn();
        show(text.working(I18n.t("login.pane.findingFlows", n.displayName())));
        later(() -> SignInCopy.choices(n, signIn.flows()), choices -> {
            synchronized (this) {
                flows = choices.stream().map(SignInCopy.Choice::flow).toList();
            }
            if (choices.isEmpty()) failed(I18n.t("login.pane.noFlows"), null);
            else if (choices.size() == 1) start(choices.getFirst().flow()); // nothing to choose: straight in
            else show(text.flows(choices));
        }, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
    }

    private void start(BridgeSignIn.Flow flow) {
        BridgeSignIn signIn = signIn();
        synchronized (this) {
            stepNumber = 0;
            lastStepId = null;
        }
        show(text.working(I18n.t("login.pane.preparing")));
        later(() -> signIn.start(flow.id()), this::render, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
    }

    private void render(BridgeSignIn.Step s) {
        int number;
        synchronized (this) {
            current = s;
            embedOpen = false;
            if (!s.stepId().equals(lastStepId)) stepNumber++; // a refreshed QR is the same step
            lastStepId = s.stepId();
            number = stepNumber;
        }
        SignIns.View base = text.step(s, number);
        if (s.isComplete()) {
            show(text.done(s));
            return;
        }
        switch (s.type()) {
            case "display_and_wait" -> {
                show(text.waiting(base, s));
                BridgeSignIn signIn = signIn();
                later(() -> signIn.await(s), this::render, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
            }
            case "user_input" -> show(text.form(base, s));
            case "cookies" -> {
                BridgeSignIn.CookieParams params = s.cookies();
                if (params == null || (!BridgeCookies.needsWindowCapture(params) && !BridgeCookies.canCollect(params))) {
                    show(text.unsupported(base));
                    return;
                }
                show(text.sending(base, I18n.t("login.pane.searchingSessions")));
                later(() -> {
                    cookies.look(params);
                    return params;
                }, p -> showCookies(s, p, ""), e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
            }
            default -> show(text.unsupported(base));
        }
    }

    private void showCookies(BridgeSignIn.Step s, BridgeSignIn.CookieParams params, String problem) {
        List<SignIns.Choice> choices = cookies.choices(params);
        int number;
        synchronized (this) {
            number = stepNumber;
        }
        SignIns.View base = text.step(s, number);
        show(choices.isEmpty() ? text.unsupported(base) : text.cookies(base, cookies.note(params), choices, problem));
    }

    private void chrome(BridgeSignIn.Step s, BridgeSignIn.CookieParams params) {
        int at;
        synchronized (this) {
            at = turn;
        }
        show(text.chromeWait());
        cookies.chrome(params, (values, problem) -> {
            synchronized (this) {
                if (cancelled || at != turn) return;
            }
            if (values == null) showCookies(s, params, problem); // closed or cancelled: the same choices again
            else {
                show(text.working(I18n.t("login.pane.connecting")));
                send(s, values);
            }
        });
    }

    /** Sends a step's answers and shows what the bridge asks next. */
    private void send(BridgeSignIn.Step s, Map<String, String> values) {
        BridgeSignIn signIn = signIn();
        values.values().stream().filter(v -> v.length() >= 3).forEach(typed::add);
        later(() -> signIn.submit(s, values), this::render, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
    }

    private void failed(String heading, @Nullable Throwable cause) {
        String detail = cause == null ? "" : cause instanceof BridgeSignIn.BridgeLoginException b ? Errors.message(b) : Errors.shown(cause);
        show(text.failed(heading, detail.isBlank() ? "" : I18n.t("login.pane.detail", hide(detail))));
    }

    /** {@code said} with every value sent in this run hidden. */
    private String hide(String said) {
        String out = said;
        for (String v : typed) out = out.replace(v, "…");
        return out;
    }

    private synchronized BridgeSignIn signIn() {
        return java.util.Objects.requireNonNull(api, "the bridge was made ready first");
    }

    private synchronized BridgeSignIn.@Nullable Step cookieStep() {
        BridgeSignIn.Step s = current;
        return !cancelled && !busy && s != null && "cookies".equals(s.type()) ? s : null;
    }

    private synchronized List<BridgeSignIn.Flow> offered() { return flows; }

    private synchronized SignIns.View shownNow() { return shown; }

    private synchronized SignIns.View shownWith(SignIns.Embed embed) { return text.withEmbed(shown, embed); }

    private void show(SignIns.View v) {
        synchronized (this) {
            if (cancelled) return;
            shown = v;
            busy = v.busy();
        }
        show.accept(v);
    }

    /** A blocking call to the bridge. */
    @FunctionalInterface
    private interface Call<T> {
        T call() throws Exception; // NOPMD: SignatureDeclareThrowsException, any of the bridge's calls, each failure shown
    }

    /** Runs {@code call} on the core's work, then {@code then} with its answer, or {@code fail}: unless something newer came, or the person left. */
    private <T> void later(Call<T> call, Consumer<T> then, Consumer<Exception> fail) {
        int at;
        synchronized (this) {
            at = ++turn;
        }
        work.execute(() -> {
            T got;
            try {
                got = call.call();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                if (live(at)) fail.accept(e);
                return;
            }
            if (live(at)) then.accept(got);
        });
    }

    private synchronized boolean live(int at) {
        if (cancelled || at != turn) return false;
        busy = false;
        return true;
    }
}
