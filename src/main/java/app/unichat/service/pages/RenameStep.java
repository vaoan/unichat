package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.model.Account;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/** The name Unichat gives an account, only to tell accounts of one network apart; blank goes back to the network's. */
final class RenameStep implements Step {
    private final String pageId;
    private final Account account;
    private volatile @Nullable String typed;

    RenameStep(String pageId, Account account) {
        this.pageId = pageId;
        this.account = account;
    }

    @Override
    public Drawn draw(Context c) {
        String alias = Core.preferences().accountAlias(account.id());
        String now = typed;
        Form f = new Form(pageId, I18n.t("accounts.nameTitle")).back();
        f.field("rename.name", I18n.t("accounts.nameTitle"),
                I18n.t("accounts.renameHint", account.network().displayName(), account.label()),
                now != null ? now : alias == null ? "" : alias, I18n.t("accounts.renamePrompt"), v -> typed = v);
        f.button("rename.save", I18n.t("common.save"), Tone.PRIMARY, () -> {
            String chosen = typed;
            if (chosen != null) Core.preferences().setAccountAlias(account.id(), chosen);
            c.steps().end(pageId);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }
}
