package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Tone;
import app.unichat.model.Account;
import app.unichat.service.Accounts;
import app.unichat.support.Errors;
import app.unichat.support.I18n;

import java.util.concurrent.CompletableFuture;

/** Disconnecting logs the account out on its bridge, so it is always asked first; how it went is a toast. */
final class DisconnectStep implements Step {
    private final String pageId;
    private final Account account;
    private volatile boolean going;

    DisconnectStep(String pageId, Account account) {
        this.pageId = pageId;
        this.account = account;
    }

    @Override
    public Drawn draw(Context c) {
        String name = Accounts.name(account);
        Form f = new Form(pageId, I18n.t("accounts.disconnectTitle")).back();
        f.text("disconnect.question", I18n.t("accounts.disconnectQ", account.network().displayName(), name), "", Tone.PLAIN);
        f.text(I18n.t(account.network().qrLogin() ? "accounts.disconnectInfoQr" : "accounts.disconnectInfo"), Tone.HELP);
        f.button("disconnect.no", I18n.t("common.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        f.button("disconnect.yes", I18n.t("accounts.disconnect"), Tone.DANGER, () -> disconnect(c, name));
        if (going) f.disabled();
        return f.done();
    }

    private CompletableFuture<String> disconnect(Context c, String name) {
        going = true;
        return c.svc().disconnectAccount(account).handle((v, err) -> {
            c.toast().accept(err == null ? I18n.t("accounts.disconnected", name)
                    : I18n.t("accounts.disconnectFailed", Errors.shown(err)));
            c.steps().end(pageId);
            c.changed().run();
            return "";
        });
    }
}
