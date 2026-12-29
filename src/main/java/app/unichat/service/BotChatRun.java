package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A sign-in through the bridge's bot chat: the login is asked for ({@code addAccount}), and what the bot says in its chat
 * since then becomes the screen — its QR, its words, a field when it asks for something, the end. The person's answers
 * go to the bot. Leaving before the end cancels the login, once.
 */
final class BotChatRun implements SignInRun, ChatService.Listener {
    /** Where the person goes from here: the window's place and toasts. */
    interface Moves {
        void picker();

        void accounts();

        /** Leaves the sheet for this chat, the login still going. */
        void openChat(String chatId);

        void toast(String text);
    }

    /** The most an answer may be: what a bot is ever asked for is far smaller. */
    static final int MOST_BYTES = 64 * 1024;
    static final String ANSWER = "answer";
    private static final Pattern LOGGED_IN_AS = Pattern.compile("(?i)successfully logged in as");

    private final ChatService svc;
    private final Network n;
    private final Supplier<Instant> now;
    private final Consumer<SignIns.View> show;
    private final Moves moves;
    private final ViewText text;
    /** What was sent to the bot, hidden in its words. */
    private final SentValues secrets = new SentValues();
    private @Nullable String bot;
    private Instant since = Instant.EPOCH;
    private @Nullable String qrUrl;
    private @Nullable Path qr;
    private boolean sent;
    /** The person chose to paste the session: the field shows whatever the bot said. */
    private boolean pasting;
    private Instant sentAt = Instant.EPOCH;
    private String problem = "";
    /** The login ended (signed in, refused) or was left on purpose: nothing cancels it. */
    private boolean over;
    private boolean cancelled;
    private boolean listening;
    /** A secret was sent in this run, when, and the network's logins then: left after, it may still sign in. */
    private boolean secretSent;
    private Instant secretAt = Instant.EPOCH;
    private java.util.Set<String> loginsBefore = java.util.Set.of();
    /** The last send to the bot, done or on its way: a cancel goes after it, never before. */
    private java.util.concurrent.CompletableFuture<?> sending = java.util.concurrent.CompletableFuture.completedFuture(null);
    /** Each {@link #begin} makes the last one's answer stale. */
    private int turn;
    /** The answer field is on the screen shown last: only then is an answer taken. */
    private boolean offersAnswer;
    /** Each read of the bot's words in turn, and the latest whose screen was shown: an older read never lands after. */
    private long reads;
    private long shownRead;
    /** An answer is on its way: another isn't taken until it's sent. */
    private boolean answering;
    /** When the last answer went: the field shows again only for a prompt newer than it. */
    private @Nullable Instant answeredAt;
    /** Where a sign-in left with its secret sent is watched. */
    private final LeftSignIns lefts;

    BotChatRun(ChatService svc, Network n, Supplier<Instant> now, Consumer<SignIns.View> show, Moves moves, LeftSignIns lefts) {
        this.lefts = lefts;
        this.svc = svc;
        this.n = n;
        this.now = now;
        this.show = show;
        this.moves = moves;
        this.text = new ViewText(n);
    }

    @Override
    public void begin() {
        int at;
        synchronized (this) {
            if (cancelled) return;
            at = ++turn;
            since = now.get().minusSeconds(2);
            bot = null;
            qrUrl = null;
            qr = null;
            sent = false;
            pasting = false;
            over = false;
            problem = "";
            answeredAt = null;
            answering = false; // an answer of the try before is that try's
        }
        lefts.endFor(n); // what the bot says from now on is this sign-in's
        show(text.working(I18n.t("accounts.preparingLogin", n.displayName())));
        var _ = svc.addAccount(n).whenComplete((chatId, err) -> started(at, chatId, err));
    }

    private void started(int at, @Nullable String chatId, @Nullable Throwable err) {
        boolean left;
        synchronized (this) {
            if (at != turn) return;
            left = cancelled;
            if (err == null && chatId != null) bot = chatId;
        }
        if (err != null || chatId == null) {
            if (!left) failed(I18n.t("accounts.startFailed", err == null ? "" : Errors.shown(err)), "");
            return;
        }
        if (left) { // left while it started: the login it started is cancelled now
            var _ = svc.cancelLogin(n, chatId);
            return;
        }
        listen(true);
        update();
    }

    @Override
    public void messagesChanged(String chatId) {
        if (chatId.equals(botChat())) update();
    }

    @Override
    public void choose(String id) {
        String chat = botChat();
        switch (id) {
            case "technicalChat" -> {
                if (chat == null) return;
                synchronized (this) {
                    over = true; // the person goes on in the bot's chat
                }
                listen(false);
                moves.openChat(chat);
            }
            case "another" -> { if (ended()) moves.picker(); }
            case "done" -> { if (ended()) moves.accounts(); }
            case "retry" -> { if (ended()) begin(); }
            default -> { /* not offered */ }
        }
    }

    @Override
    public void submit(Map<String, String> values) {
        String chat = botChat();
        String answer = values.getOrDefault(ANSWER, "").strip();
        if (chat == null || answer.isEmpty()) return;
        if (answer.getBytes(StandardCharsets.UTF_8).length > MOST_BYTES) {
            synchronized (this) {
                problem = I18n.t("login.wizard.tooLong");
            }
            update();
            return;
        }
        Instant at = now.get();
        int try0;
        synchronized (this) {
            if (!offersAnswer || answering) return; // no field to send it from, or one already on its way
            answering = true;
            problem = "";
            try0 = turn;
        }
        var _ = sendToBot(answer, List.of(answer)).whenComplete((ok, err) -> {
            synchronized (this) {
                if (turn != try0) return; // started again meanwhile: this answer was the try before's
                answering = false;
                if (err == null) answeredAt = at; // the field goes until the bot asks again
            }
            if (err != null) moves.toast(I18n.t("login.sendFailed", Errors.shown(err)));
            update();
        });
    }

    /**
     * Sends {@code answer} to the bot as the person's, {@code hidden} hidden in the bot's words from now on (it may answer
     * before the send is done); failed when there's no bot chat yet, or the login is over or left.
     */
    java.util.concurrent.CompletableFuture<Void> sendToBot(String answer, java.util.Collection<String> hidden) {
        secrets.add(hidden);
        java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
        java.util.Set<String> logins = svc.accounts().stream().filter(a -> a.network() == n).map(app.unichat.model.Account::id)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Instant at = now.get();
        String chat;
        synchronized (this) {
            chat = bot;
            if (chat == null || over || cancelled) return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("No login waits"));
            sending = done;
            if (!secretSent) {
                secretSent = true;
                secretAt = at;
                loginsBefore = logins;
            }
        }
        var _ = svc.sendText(chat, answer, null).whenComplete((ok, err) -> {
            if (err == null) done.complete(null);
            else done.completeExceptionally(err);
        });
        return done;
    }

    /** The person will paste what the bot needs: the field shows until something is sent. */
    void paste() {
        synchronized (this) {
            pasting = true;
        }
        update();
    }

    /** A session (cookies, a token) was sent to the bot: the field hides until it asks again. */
    void sent() {
        synchronized (this) {
            sent = true;
            sentAt = now.get();
            problem = "";
        }
        update();
    }

    /** Sending a session failed ({@code why}): back to asking for one. */
    void sendFailed(String why) {
        synchronized (this) {
            sent = false;
            problem = why;
        }
        update();
    }

    @Override
    public void cancel() {
        String chat;
        boolean cancel;
        java.util.concurrent.CompletableFuture<?> before;
        boolean left;
        Instant at;
        java.util.Set<String> logins;
        synchronized (this) {
            if (cancelled) return;
            cancelled = true;
            chat = bot;
            cancel = !over && chat != null;
            before = sending;
            left = cancel && secretSent;
            at = secretAt;
            logins = loginsBefore;
        }
        listen(false);
        if (left) lefts.watch(svc, n, java.util.Objects.requireNonNull(chat), at, logins); // undone, unseen
        if (cancel) {
            // After a send on its way: cancelled first, the bridge would keep the secret as an unknown command.
            var _ = before.handle((_, _) -> null).thenCompose(_ -> svc.cancelLogin(n, java.util.Objects.requireNonNull(chat))); // lgtm[java/unused-parameter] unnamed (_): CodeQL counts Java 22's unnamed parameters as ones never used
        }
    }

    /** Draws what the bot said last, since the start: its QR, its words, the end. */
    private void update() {
        String chat = botChat();
        if (chat == null || stopped()) return;
        Instant from;
        long read;
        synchronized (this) {
            from = since;
            read = ++reads;
        }
        String lastQr = null;
        Message lastText = null;
        for (Message m : svc.messages(chat)) {
            if (m.outgoing() || m.deleted() || m.timestamp().isBefore(from)) continue;
            String image = m.mediaUrl();
            if (m.type() == MessageType.IMAGE && image != null) lastQr = image;
            else if (!m.body().isBlank()) lastText = m;
        }
        if (lastText != null && SignInTexts.loggedIn(lastText.body())) {
            succeeded(secrets.hide(lastText.body()));
            return;
        }
        if (lastText != null && SignInTexts.failed(lastText.body())) {
            failed(I18n.t("login.wizard.failed", n.displayName()), I18n.t("login.wizard.bridgeAnswered", secrets.hide(lastText.body())));
            return;
        }
        if (lastQr != null) fetch(lastQr);
        showScreen(chat, lastText, read);
    }

    /**
     * Makes the bot chat's screen from what it said last, in {@code read}, and shows it, under one lock: one made before
     * a send or the end never lands after it with an older field, nor one of an older read after a newer one's (the
     * messages are read before, outside the lock).
     */
    private synchronized void showScreen(String chat, @Nullable Message said, long read) {
        if (cancelled || over || read < shownRead) return;
        shownRead = read;
        show(screen(chat, said), false);
    }

    private SignIns.View screen(String chat, @Nullable Message said) {
        boolean asks;
        String heading;
        Path picture;
        String problemNow;
        synchronized (this) {
            // After a session was sent, only a prompt newer than the send asks again.
            asks = said == null ? !sent && !n.qrLogin()
                    : SignInTexts.asksInput(said.body(), n) && (!sent || said.timestamp().isAfter(sentAt));
            asks = asks || (pasting && !sent);
            // An answer sent: only a prompt newer than it asks again; nothing while it's on its way.
            Instant answered = answeredAt;
            asks = asks && !answering && (answered == null || (said != null && said.timestamp().isAfter(answered)));
            heading = sent ? I18n.t("login.wizard.sessionSent") : SignInTexts.instructions(n);
            picture = qr;
            problemNow = problem;
        }
        SignIns.Shown shown = picture == null ? null : new SignIns.Shown(SignIns.Shown.Kind.QR, null, picture, "",
                I18n.t("login.wizard.qrA11y", n.displayName()), "", "");
        List<SignIns.Field> fields = asks ? List.of(new SignIns.Field(ANSWER, SignInTexts.promptFor(n), SignIns.Input.LONG_TEXT,
                SignInTexts.promptFor(n), "", List.of(), "")) : List.of();
        String status = said == null ? "" : I18n.t("login.wizard.bridgeSays", secrets.hide(said.body()));
        SignIns.Choice technical = new SignIns.Choice("technicalChat", I18n.t("login.wizard.technicalChat"), "", SignIns.Look.LINK,
                true, false, "", I18n.t("login.wizard.technicalChat"), chat);
        return text.botChat(heading, shown, status, fields, I18n.t("login.wizard.send"), List.of(technical), problemNow,
                problemNow.isEmpty() ? null : ANSWER);
    }

    /** The bot's latest QR, fetched once; shown if it is still the latest when it arrives. */
    private void fetch(String url) {
        synchronized (this) {
            if (url.equals(qrUrl)) return;
            qrUrl = url;
        }
        var _ = svc.media(url, 0, 0).thenAccept(p -> {
            synchronized (this) {
                if (!url.equals(qrUrl)) return;
                qr = p;
            }
            update();
        });
    }

    private void succeeded(String said) {
        if (!end()) return;
        String who = LOGGED_IN_AS.matcher(said).replaceAll(Matcher.quoteReplacement(I18n.t("login.wizard.loggedInAs")));
        show(text.botDone(I18n.t("login.wizard.connected", n.displayName()), List.of(who, I18n.t("login.wizard.chatsComing")),
                List.of(ViewText.choice("another", I18n.t("login.wizard.addAnother"), SignIns.Look.SECONDARY),
                        ViewText.choice("done", I18n.t("common.done"), SignIns.Look.PRIMARY))), true);
    }

    private void failed(String heading, String why) {
        if (!end()) return;
        show(text.failed(heading, why), true);
    }

    /** The login is over: nothing it says later changes the screen. False when it already was, or was left. */
    private boolean end() {
        synchronized (this) {
            if (over || cancelled) return false;
            over = true;
        }
        listen(false);
        return true;
    }

    /** Starts or stops hearing the bot; never on a run that was left, even one left while it started to. */
    private void listen(boolean on) {
        synchronized (this) {
            if (listening == on || (on && cancelled)) return;
            listening = on;
        }
        if (!on) {
            svc.removeListener(this);
            return;
        }
        svc.addListener(this);
        synchronized (this) {
            if (!cancelled) return;
            listening = false; // left while it was added: the leaving's removal came first
        }
        svc.removeListener(this);
    }

    private synchronized @Nullable String botChat() { return bot; }

    private synchronized boolean ended() { return over && !cancelled; }

    private synchronized boolean stopped() { return over || cancelled; }

    /**
     * Shows {@code v} unless left or, for a screen on the way to the end ({@code ending} false), unless the login is
     * over: made and shown under one lock, one made before the end never lands after it. It shows under this lock: the
     * window's sign-in never calls into a run under its own ({@code WindowSignIns.stop}).
     */
    private synchronized void show(SignIns.View v, boolean ending) {
        if (cancelled || (over && !ending)) return;
        offersAnswer = !ending && v.fields().stream().anyMatch(f -> ANSWER.equals(f.id()));
        show.accept(v);
    }

    private void show(SignIns.View v) { show(v, false); }
}
