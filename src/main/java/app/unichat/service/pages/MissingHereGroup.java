package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.service.SignInTexts;
import app.unichat.support.Formats;
import app.unichat.support.I18n;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * "Falta en este equipo" ({@link MissingHere}), a line each: network, account, what to do and its way in. A device
 * network is linked here (that network's sign-in); Google Messages says on which computer it works and when that was
 * last seen, and "Traer aquí" first warns that it stops working there ({@link BringHereStep}). Every name from the
 * cloud is only text.
 */
final class MissingHereGroup {
    private MissingHereGroup() {}

    /** Its group in {@code f}, while the other computers have anything this one doesn't. */
    static void add(Form f, Context c, String pageId, CloudSync cloud) {
        List<MissingHere.Item> items = MissingHere.of(cloud.computers(), c.svc());
        if (items.isEmpty()) return;
        f.group(I18n.t("missingHere.title"), I18n.t("missingHere.help"));
        for (int i = 0; i < items.size(); i++) {
            MissingHere.Item it = items.get(i);
            String id = "missing." + i;
            String network = it.network().displayName();
            String what = what(c, it);
            f.text(id, network + " · " + it.account(), what, Tone.PLAIN).a11y(network + ", " + it.account() + ": " + what);
            switch (it.kind()) {
                case LINK_HERE -> f.button(id + ".link", I18n.t("missingHere.linkHere"), Tone.PLAIN, () -> signIn(c, it.network()))
                        .a11y(I18n.t("missingHere.linkHereA11y", network, it.account()));
                case GOOGLE_MESSAGES_ELSEWHERE -> f.button(id + ".bring", I18n.t("missingHere.bringHere"), Tone.PLAIN, () -> {
                    c.steps().begin(pageId, new BringHereStep(pageId, it));
                    return CompletableFuture.completedFuture("");
                }).a11y(I18n.t("missingHere.bringHereA11y", network, computer(it)));
            }
        }
    }

    /** What the line says to do, or where the account works and when that computer was last seen. */
    private static String what(Context c, MissingHere.Item it) {
        return switch (it.kind()) {
            case LINK_HERE -> SignInTexts.method(it.network());
            case GOOGLE_MESSAGES_ELSEWHERE -> {
                var seen = it.seen();
                yield I18n.t("missingHere.elsewhere", computer(it), seen == null ? "" : Formats.ago(seen, c.clock().instant()));
            }
        };
    }

    /** That network's sign-in, in this window. */
    static CompletableFuture<String> signIn(Context c, Network n) {
        c.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, n, SignIns.PAGE));
        return CompletableFuture.completedFuture("");
    }

    static String computer(MissingHere.Item it) {
        String where = it.computer();
        return where == null ? "" : where;
    }

    /** "Traer aquí", asked first: Google Messages works on one computer at a time. "Cancelar" comes first. */
    private record BringHereStep(String pageId, MissingHere.Item it) implements Step {
        @Override
        public Drawn draw(Context c) {
            String network = it.network().displayName();
            String where = computer(it);
            String warns = I18n.t("missingHere.bringWarning", where);
            Form f = new Form(pageId, I18n.t("missingHere.bringHereA11y", network, where)).back();
            f.text("missing.warning", warns, "", Tone.WARNING);
            f.button("missing.cancel", I18n.t("common.cancel"), Tone.PLAIN, () -> {
                c.steps().end(pageId);
                return CompletableFuture.completedFuture("");
            }).a11y((warns.endsWith(".") ? warns : warns + ".") + " " + I18n.t("common.cancel"));
            f.button("missing.bring", I18n.t("missingHere.bringHere"), Tone.DANGER, () -> {
                c.steps().end(pageId);
                return signIn(c, it.network());
            }).a11y(I18n.t("missingHere.bringSureA11y", network, where));
            return f.done();
        }
    }
}
