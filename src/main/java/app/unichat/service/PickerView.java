package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.I18n;

import java.util.ArrayList;
import java.util.List;

/** The networks to add an account of, each with its way in, and the bridges' risk said once before the person picks. */
final class PickerView {
    private PickerView() {}

    /** The picker for {@code svc}: one card per bridged network, those whose bridge is missing disabled. */
    static SignIns.View of(ChatService svc) {
        List<Network> available = svc.availableNetworks();
        List<app.unichat.model.Account> accounts = svc.accounts(); // once: it walks every room
        List<SignIns.Choice> cards = new ArrayList<>();
        for (Network n : Network.values()) {
            if (!n.isBridged()) continue;
            boolean ok = available.contains(n);
            int count = Accounts.of(accounts, n).size();
            String detail = ok ? SignInTexts.method(n) : I18n.t("accounts.bridgeMissing");
            String a11y = n.displayName() + ", " + detail + (count > 0 ? ", " + I18n.t("accounts.connectedA11y", count) : "");
            cards.add(new SignIns.Choice("network:" + n.name(), n.displayName(), detail, SignIns.Look.CARD, ok, false,
                    count > 0 ? I18n.n("accounts.connectedCount", count) : "", a11y, ""));
        }
        return new SignIns.View(SignIns.Screen.PICKER, I18n.t("accounts.add"), I18n.t("common.back"), I18n.t("accounts.pickNetwork"),
                "", List.of(), I18n.t("accounts.riskNotice"), null, List.of(), "", cards, "", false, "", null, null, null);
    }
}
