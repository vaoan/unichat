package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.SettingsPages;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** The screens of a network's sign-in, in the person's words: each a {@link SignIns.View} a window draws as it is. */
final class ViewText {
    private final Network n;

    ViewText(Network n) {
        this.n = n;
    }

    private String title() { return I18n.t("login.connectTitle", n.displayName()); }

    private static String back() { return I18n.t("common.back"); }

    /** Something on its way, said in {@code status}. */
    SignIns.View working(String status) {
        return new SignIns.View(SignIns.Screen.WORKING, title(), back(), "", "", List.of(), "", null, List.of(), "", List.of(),
                status, true, "", null, null, null);
    }

    /** Telegram's own keys, asked first: the group as the Networks page draws it. */
    SignIns.View keys(SettingsPages.Group group) {
        return new SignIns.View(SignIns.Screen.TELEGRAM_KEYS, title(), back(), "", "", List.of(), "", null, List.of(), "",
                List.of(), "", false, "", null, null, group);
    }

    /** Chrome open, with a way to close it. */
    SignIns.View chromeWait() {
        return new SignIns.View(SignIns.Screen.WORKING, title(), back(), "", "", List.of(), "", null, List.of(), "",
                List.of(choice(SignInRun.CANCEL, I18n.t("common.cancel"), SignIns.Look.SECONDARY)), I18n.t("login.pane.chromeWait"), true, "", null, null, null);
    }

    /** The bridge's ways in, those it doesn't know under "More options". */
    SignIns.View flows(List<SignInCopy.Choice> choices) {
        List<SignIns.Choice> cards = choices.stream().map(c -> {
            String sub = c.subtitle() == null ? "" : c.subtitle();
            return new SignIns.Choice("flow:" + c.flow().id(), c.title(), sub, SignIns.Look.CARD, true, c.advanced(), "",
                    sub.isEmpty() ? c.title() : c.title() + ". " + sub, "");
        }).toList();
        return new SignIns.View(SignIns.Screen.FLOWS, title(), back(), I18n.t("login.pane.howToConnect", n.displayName()), "", List.of(),
                "", null, List.of(), "", cards, "", false, "", null, null, null);
    }

    /** Step {@code number} of a login, as its copy says it, with nothing to do on it yet. */
    SignIns.View step(BridgeSignIn.Step s, int number) {
        SignInCopy.StepText copy = SignInCopy.step(n, s);
        return new SignIns.View(SignIns.Screen.STEP, title(), back(), copy.title(), I18n.t("login.pane.step", number), copy.steps(), "",
                null, List.of(), "", List.of(), "", false, "", null, null, null);
    }

    /** A step that shows something and waits for the person to act on their phone. */
    SignIns.View waiting(SignIns.View base, BridgeSignIn.Step s) {
        return with(base, shown(s), I18n.t("login.pane.waitingPhone"), true);
    }

    /** A step whose fields the person fills. */
    SignIns.View form(SignIns.View base, BridgeSignIn.Step s) {
        List<SignIns.Field> fields = s.fields().stream().map(f -> new SignIns.Field(f.id(), SignInFields.label(f), SignInFields.input(f),
                SignInFields.placeholder(f), f.defaultValue() == null ? "" : f.defaultValue(), f.options(),
                f.description() != null && "select".equals(f.type()) ? f.description() : "")).toList();
        return new SignIns.View(base.screen(), base.title(), base.back(), base.heading(), base.step(), base.lines(), base.note(), null,
                fields, I18n.t("common.continue"), List.of(), "", false, "", null, null, null);
    }

    /** A cookie step: where the session can come from. */
    SignIns.View cookies(SignIns.View base, String note, List<SignIns.Choice> choices, String problem) {
        return new SignIns.View(SignIns.Screen.COOKIES, base.title(), base.back(), base.heading(), base.step(), base.lines(), note, null,
                List.of(), "", choices, "", false, problem, null, null, null);
    }

    /** A step Unichat can't show: the bot's chat instead. */
    SignIns.View unsupported(SignIns.View base) {
        return new SignIns.View(base.screen(), base.title(), base.back(), base.heading(), base.step(), base.lines(),
                I18n.t("login.pane.unsupported"), null, List.of(), "", List.of(choice("botChat", I18n.t("login.pane.useBotChat"), SignIns.Look.PRIMARY)),
                "", false, "", null, null, null);
    }

    /** The bot's chat as a screen: what to do, its QR, what it said, the answer it asks for. */
    SignIns.View botChat(String heading, SignIns.@Nullable Shown shown, String status, List<SignIns.Field> fields, String submit,
                         List<SignIns.Choice> choices, String problem, @Nullable String problemField) {
        return new SignIns.View(SignIns.Screen.BOT_CHAT, title(), back(), heading, "", List.of(), "", shown, fields, submit, choices,
                status, false, problem, problemField, null, null);
    }

    /** Where a cookie network's session comes from, on the bot's path. */
    SignIns.View botCookies(String note, List<SignIns.Choice> choices, String status, boolean busy, SignIns.@Nullable Embed embed) {
        return new SignIns.View(SignIns.Screen.COOKIES, title(), back(), I18n.t("login.cookies.choose", n.displayName()), "", List.of(), note,
                null, List.of(), "", choices, status, busy, "", null, embed, null);
    }

    /** Where Discord's token comes from: discord.com in the window or in Chrome. */
    SignIns.View discord(List<SignIns.Choice> choices, String status, boolean busy, SignIns.@Nullable Embed embed) {
        return new SignIns.View(SignIns.Screen.DISCORD, title(), back(), I18n.t("login.discord.connect"), "", List.of(), I18n.t("login.discord.help"),
                null, List.of(), "", choices, status, busy, "", null, embed, null);
    }

    /** Signed in through the bot: what it said, and where to go next. */
    SignIns.View botDone(String heading, List<String> lines, List<SignIns.Choice> choices) {
        return new SignIns.View(SignIns.Screen.DONE, title(), null, heading, "", lines, "", null, List.of(), "", choices, "", false, "", null, null, null);
    }

    /** Signed in. */
    SignIns.View done(BridgeSignIn.Step s) {
        return new SignIns.View(SignIns.Screen.DONE, title(), null, SignInCopy.step(n, s).title(), "", List.of(), I18n.t("login.pane.chatsComing"),
                null, List.of(), "", List.of(choice("done", I18n.t("common.done"), SignIns.Look.PRIMARY)), "", false, "", null, null, null);
    }

    /** It couldn't go on: why, and a way to try again. */
    SignIns.View failed(String heading, String problem) {
        return new SignIns.View(SignIns.Screen.FAILED, title(), back(), heading, "", List.of(), "", null, List.of(), "",
                List.of(choice("retry", I18n.t("login.wizard.retry"), SignIns.Look.PRIMARY)), "", false, problem, null, null, null);
    }

    /** {@code v} saying {@code problem} about the field {@code field}. */
    SignIns.View problem(SignIns.View v, String problem, @Nullable String field) {
        return new SignIns.View(v.screen(), v.title(), v.back(), v.heading(), v.step(), v.lines(), v.note(), v.shown(), v.fields(), v.submit(),
                v.choices(), "", false, problem, field, null, v.keys());
    }

    /** {@code v} while what the person gave is on its way. */
    SignIns.View sending(SignIns.View v, String status) {
        return new SignIns.View(v.screen(), v.title(), v.back(), v.heading(), v.step(), v.lines(), v.note(), v.shown(), v.fields(), v.submit(),
                v.choices(), status, true, "", null, null, v.keys());
    }

    private static final java.util.concurrent.atomic.AtomicInteger ASKS = new java.util.concurrent.atomic.AtomicInteger();

    /** A number for the person's ask for a window's own site, new in the whole core ({@code SignIns.Embed.asked}). */
    static int nextAsk() { return ASKS.incrementAndGet(); }

    /** {@code v} asking the window to open {@code embed}. */
    SignIns.View withEmbed(SignIns.View v, SignIns.Embed embed) {
        return new SignIns.View(v.screen(), v.title(), v.back(), v.heading(), v.step(), v.lines(), v.note(), v.shown(), v.fields(), v.submit(),
                v.choices(), v.status(), v.busy(), v.problem(), v.problemField(), embed, v.keys());
    }

    private static SignIns.View with(SignIns.View v, SignIns.@Nullable Shown shown, String status, boolean busy) {
        return new SignIns.View(v.screen(), v.title(), v.back(), v.heading(), v.step(), v.lines(), v.note(), shown, v.fields(), v.submit(),
                v.choices(), status, busy, "", null, null, v.keys());
    }

    /** What a waiting step shows: a QR, a code to type on the phone, or emoji to compare. */
    private SignIns.@Nullable Shown shown(BridgeSignIn.Step s) {
        BridgeSignIn.Display d = s.display();
        String data = d == null ? null : d.data();
        if (d == null || data == null) return null;
        return switch (d.type()) {
            case "qr" -> new SignIns.Shown(SignIns.Shown.Kind.QR, QrCodes.modules(data), null, "", I18n.t("login.wizard.qrA11y", n.displayName()),
                    "", I18n.t("login.pane.qrRenews"));
            case "code" -> new SignIns.Shown(SignIns.Shown.Kind.CODE, null, null, data, I18n.t("login.pane.codeA11y", data), I18n.t("common.copy"), "");
            case "emoji" -> new SignIns.Shown(SignIns.Shown.Kind.EMOJI, null, null, data, I18n.t("login.pane.emojiA11y", data), "", "");
            default -> null;
        };
    }

    static SignIns.Choice choice(String id, String title, SignIns.Look look) {
        return new SignIns.Choice(id, title, "", look, true, false, "", title, "");
    }
}
