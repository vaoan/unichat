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
    private final SentValues typed = new SentValues();
    private @Nullable BridgeSignIn api;
    private volatile BridgeSignIn.@Nullable Step current;
    private @Nullable String lastStepId;
    private int stepNumber;
    private List<BridgeSignIn.Flow> flows = List.of();
    /** The flow to go straight to when offered; null for the choice. */
    private @Nullable String first;
    private SignIns.View shown = SignIns.View.NONE;
    /** Which call's answer may still show: each new call, or leaving, makes the last one's stale. */
    private int turn;
    private boolean busy;
    private boolean embedOpen;
    private boolean cancelled;
    /** The step on screen is one a sign-in by itself left ({@link SignsInShared#leftAt}): one the bridge lost starts over. */
    private boolean resumed;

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

    /** This run goes straight to the bridge's flow {@code flowId} when it offers it (null: the choice); before {@link #begin}. */
    BridgeFlowRun first(@Nullable String flowId) {
        synchronized (this) {
            first = flowId;
        }
        return this;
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
            BridgeSignIn.Step left = access.sharedSignIn().leftAt(n);
            if (left == null) {
                loadFlows();
                return;
            }
            synchronized (this) {
                resumed = true; // a sign-in by itself left its login here for the person: only this step is left
            }
            render(left);
        }, e -> failed(I18n.t("accounts.prepareFailed", n.displayName(), hide(Errors.shown(e))), null));
    }

    @Override
    public void choose(String id) {
        BridgeSignIn.Step step;
        synchronized (this) {
            if (!claim(id)) return; // only what the screen offers, one at a time
            step = current;
        }
        if (!act(id, step)) release();
    }

    /** Does what {@code id} says on {@code step}; false when it did nothing after all. */
    private boolean act(String id, BridgeSignIn.@Nullable Step step) {
        BridgeSignIn.CookieParams params = step == null ? null : step.cookies();
        switch (id) {
            case "done" -> {
                if (step == null || !step.isComplete()) return false;
                done.run();
            }
            case "retry" -> retry();
            case "botChat" -> useBotChat.run();
            case "chrome" -> {
                if (step == null || params == null) return false;
                chrome(step, params);
            }
            case CANCEL -> cookies.stopChrome();
            case "here" -> {
                if (params == null) return false;
                int asked;
                synchronized (this) {
                    embedOpen = true;
                    asked = SignIns.Embed.nextAsk();
                }
                show(shownWith(cookies.embed(params).asked(asked)));
            }
            default -> {
                return other(id, step, params);
            }
        }
        return true;
    }

    /** A flow or a session found. */
    private boolean other(String id, BridgeSignIn.@Nullable Step step, BridgeSignIn.@Nullable CookieParams params) {
        if (id.startsWith("flow:")) {
            BridgeSignIn.Flow flow = offered().stream().filter(f -> id.equals("flow:" + f.id())).findFirst().orElse(null);
            if (flow == null) return false;
            start(flow);
            return true;
        }
        Map<String, String> values = step == null || params == null ? null : cookies.values(params, id);
        if (step == null || values == null) return false;
        show(text.sending(shownNow(), I18n.t("login.pane.connecting")));
        send(step, values);
        return true;
    }

    @Override
    public void submit(Map<String, String> values) {
        BridgeSignIn.Step step;
        synchronized (this) {
            step = current;
            if (cancelled || busy || step == null || !"user_input".equals(step.type()) || shown.fields().isEmpty()) return;
            busy = true; // until the problem or the answer shows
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
    public boolean useCookieFile(Path file) {
        BridgeSignIn.Step step = claimCookieStep(SignIns.Look.FILE);
        BridgeSignIn.CookieParams params = step == null ? null : step.cookies();
        if (step == null || params == null) return false; // no file was asked for: not taken
        show(text.sending(shownNow(), I18n.t("login.pane.connecting")));
        later(() -> cookies.read(cookies.spec(params), file), () -> app.unichat.support.UploadFolder.discard(file), r -> {
            CookieTxtResult.Kind kind = r.kind();
            if (kind == CookieTxtResult.Kind.OK && r.cookies() != null) {
                send(step, BridgeCookies.values(params, java.util.Objects.requireNonNull(r.cookies())));
            } else {
                showCookies(step, params, kind == CookieTxtResult.Kind.MISSING ? SignInTexts.missingMessage(n, r.missing())
                        : java.util.Objects.requireNonNullElse(r.message(), ""));
            }
        }, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
        return true;
    }

    @Override
    public void captured(Map<String, String> values) {
        BridgeSignIn.Step step;
        synchronized (this) {
            step = embedOpen ? claimCookieStep(null) : null;
            if (step == null) return; // nothing was opened to give these, or an answer is on its way
            embedOpen = false;
        }
        show(text.working(I18n.t("login.pane.connecting")));
        send(step, fields(step, values));
    }

    /**
     * What the window's site gave, by the bridge's field ids: a site's cookies come by name ({@code SignIns.Embed}), what
     * its pages send already by those ids.
     */
    private Map<String, String> fields(BridgeSignIn.Step step, Map<String, String> given) {
        BridgeSignIn.CookieParams params = step.cookies();
        if (params == null || BridgeCookies.needsWindowCapture(params)) return given;
        return BridgeCookies.values(params, BridgeCookies.spec(n, params).select(given));
    }

    @Override
    public void cancel() {
        BridgeSignIn.Step step;
        BridgeSignIn signIn;
        boolean wasResumed;
        synchronized (this) {
            cancelled = true;
            turn++;
            step = current;
            signIn = api;
            wasResumed = resumed;
            resumed = false;
        }
        cookies.cancel();
        if (wasResumed && step != null && !step.isComplete()) access.sharedSignIn().leftGone(n); // its line says it starts over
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
            List<BridgeSignIn.Flow> offered = choices.stream().map(SignInCopy.Choice::flow).toList();
            String straight;
            synchronized (this) {
                flows = offered;
                straight = first;
            }
            BridgeSignIn.Flow asked = offered.stream().filter(f -> f.id().equals(straight)).findFirst().orElse(null);
            if (choices.isEmpty()) failed(I18n.t("login.pane.noFlows"), null);
            else if (asked != null) start(asked); // asked for this one (a phone-link notice's QR): straight in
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
        later(() -> heard(signIn.start(flow.id())), this::render, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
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
            show(text.done(s)); // its logins were read again as it was heard
            return;
        }
        switch (s.type()) {
            case "display_and_wait" -> {
                show(text.waiting(base, s));
                BridgeSignIn signIn = signIn();
                later(() -> heard(signIn.await(s)), this::render, e -> failed(I18n.t("login.pane.failed", n.displayName()), e));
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
    private void send(BridgeSignIn.Step s, Map<String, String> given) {
        BridgeSignIn signIn = signIn();
        BridgeSignIn.CookieParams params = s.cookies();
        Map<String, String> values = params == null ? given : BridgeCookies.checked(params, given); // only what the step asks
        typed.add(given.values());
        later(() -> {
            BridgeSignIn.Step next = heard(signIn.submit(s, values));
            access.sharedSignIn().answered(n, s, values, next);
            return next;
        }, this::render, e -> {
            if (startOver(e)) {
                access.sharedSignIn().leftGone(n); // its line says it starts over
                loadFlows();
            }
            else failed(I18n.t("login.pane.failed", n.displayName()), e);
        });
    }

    /** Whether {@code e} says the bridge lost a login a sign-in by itself left here: then it starts over, once. */
    private synchronized boolean startOver(Exception e) {
        boolean gone = resumed && e instanceof BridgeSignIn.BridgeLoginException b && "M_NOT_FOUND".equals(b.errcode());
        resumed = false;
        return gone;
    }

    private void failed(String heading, @Nullable Throwable cause) {
        String detail = cause == null ? "" : cause instanceof BridgeSignIn.BridgeLoginException b ? Errors.message(b) : Errors.shown(cause);
        show(text.failed(heading, detail.isBlank() ? "" : I18n.t("login.pane.detail", hide(detail))));
    }

    /** {@code said} with every value sent in this run hidden. */
    private String hide(String said) {
        return typed.hide(said);
    }

    private synchronized BridgeSignIn signIn() {
        return java.util.Objects.requireNonNull(api, "the bridge was made ready first");
    }

    /**
     * The cookie step on screen, now busy with what the person gave; null (and nothing claimed) when there is none, an
     * answer is already on its way, or the screen offers no {@code look} choice (null: any).
     */
    private synchronized BridgeSignIn.@Nullable Step claimCookieStep(SignIns.@Nullable Look look) {
        BridgeSignIn.Step s = current;
        if (cancelled || busy || s == null || !"cookies".equals(s.type())) return null;
        if (look != null && shown.choices().stream().noneMatch(c -> c.look() == look && c.enabled())) return null;
        busy = true;
        return s;
    }

    /** Whether {@code id} may be done now: the screen offers it, and nothing else is on its way (but closing Chrome). */
    private synchronized boolean claim(String id) {
        if (cancelled || !SignInRun.mayPress(id, shown, busy)) return false;
        busy = true; // closing Chrome finds it so already
        return true;
    }

    private synchronized void release() { busy = false; }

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
        later(call, () -> { }, then, fail);
    }

    /** The same, {@code dropped} run when the call won't be made (left, or something newer came, before it ran). */
    private <T> void later(Call<T> call, Runnable dropped, Consumer<T> then, Consumer<Exception> fail) {
        int at;
        synchronized (this) {
            at = ++turn;
            busy = true; // until its answer is shown
        }
        work.execute(() -> {
            if (!live(at)) {
                dropped.run(); // left, or something newer came, before it ran
                return;
            }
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

    /**
     * The bridge's answer, heard on the core's work: a sign-in it completed has its logins read again now, left or not
     * (the person may have left as it signed in, or close the screen rather than press Done).
     */
    private BridgeSignIn.Step heard(BridgeSignIn.Step s) {
        if (s.isComplete()) access.loginFinished(n);
        return s;
    }

    /** Whether the answer of the call made on {@code at} may still show (it stays busy until what it leads to shows). */
    private synchronized boolean live(int at) {
        return !cancelled && at == turn;
    }
}
