package app.unichat.service.pages;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.VaultView;
import app.unichat.service.ChatService;
import app.unichat.service.CloudRecovery;
import app.unichat.service.CloudTexts;
import app.unichat.service.Session;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Recuperar desde la nube" on a fresh Unichat: connect the cloud (skipped when one is), a first round, then by how the
 * vault stands here: open, what came by part (a part the round says didn't open is marked, never ticked), the accounts
 * signing in by themselves and what's missing here; there but not open, its ways in, then another round; none, what
 * came plain and that sessions travel only in a vault. Each window has its own way through it; the cloud is followed
 * only while one shows it, and the connect form or a round it waits for is never drawn over.
 */
final class RecoverPage implements PageMaker {
    static final String ID = CloudRecovery.PAGE;

    /** Where one window is: connecting, waiting for its round, or shown by the state the status says. */
    private enum Phase { CONNECT, ROUND, SHOWN, FAILED }

    private static final class Way {
        volatile Phase phase;
        volatile String failed = "";
        /** What the round it waited for says didn't open or was replaced; null for nothing. */
        volatile CloudSync.@Nullable Notice notice;

        Way(Phase phase) { this.phase = phase; }
    }

    private final Map<String, Way> ways = new ConcurrentHashMap<>();
    private final CloudConnect connect = new CloudConnect();
    private final VaultWaysIn waysIn = new VaultWaysIn();
    private final VaultReads reads = new VaultReads();
    private final SharedSignInsGroup signIns = new SharedSignInsGroup();

    @Override public String id() { return ID; }

    @Override public String titleKey() { return "recover.title"; }

    @Override public boolean listed() { return false; }

    @Override public boolean followsCloud() { return true; }

    @Override public String backTo() { return Book.ACCOUNTS; }

    @Override
    public void left(String window) {
        ways.remove(window);
        connect.left(window);
        connect.forget(window);
        waysIn.forget(window);
        signIns.forget(window);
    }

    /** Whether a window with session {@code s} is offered recovering: {@link CloudRecovery#offered}. */
    static boolean offered(ChatService svc, @Nullable Session s) {
        return CloudRecovery.offered(svc, s == null ? null : s.cloud());
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(id(), I18n.t(titleKey())).back();
        f.text(I18n.t("recover.intro"), Tone.HELP);
        Session s = c.session();
        CloudSync cloud = s == null ? null : s.cloud();
        if (cloud == null || !offered(c.svc(), s)) return f.text("recover.unavailable", I18n.t("settings.cloud.unavailable"), "", Tone.HELP).done();
        Way w = way(c, cloud);
        switch (w.phase) {
            case CONNECT -> connect.add(f, c, a -> { var _ = round(c, cloud, w); });
            case ROUND -> {
                f.text("recover.reading", I18n.t("recover.reading"), "", Tone.HELP);
                f.progress("recover.progress", I18n.t("recover.reading"), null);
            }
            case FAILED -> {
                f.text("recover.failed", w.failed, "", Tone.WARNING);
                retry(f, c, cloud, w);
            }
            case SHOWN -> shown(f, c, cloud, w);
        }
        return f.done();
    }

    /** {@code c}'s window's way through the page: a new one connects first, or starts its round with the cloud connected. */
    private Way way(Context c, CloudSync cloud) {
        Way had = ways.get(c.window());
        if (had != null) return had;
        Way fresh = new Way(Core.cloudAccounts().saved() == null ? Phase.CONNECT : Phase.ROUND);
        Way raced = ways.putIfAbsent(c.window(), fresh);
        if (raced != null) return raced;
        if (fresh.phase == Phase.ROUND) go(c, cloud, fresh, cloud.syncNow()); // outside the map's update: it may end at once
        return fresh;
    }

    private CompletableFuture<String> round(Context c, CloudSync cloud, Way w) {
        waitFor(c, cloud, w, cloud.syncNow());
        return CompletableFuture.completedFuture("");
    }

    /** {@code round} under way for {@code w}: the page shows it going, then what it found. */
    private void waitFor(Context c, CloudSync cloud, Way w, CompletableFuture<CloudSync.Status> round) {
        w.phase = Phase.ROUND;
        go(c, cloud, w, round);
        c.changed().run();
    }

    /**
     * Once {@code round} is done, what the status says then; what came is that round's own notice, never a later round's
     * (one that finds nothing more to say clears it). A window waits for one round at a time: the page shows it going.
     */
    private void go(Context c, CloudSync cloud, Way w, CompletableFuture<CloudSync.Status> round) {
        var _ = round.whenComplete((st, err) -> {
            CloudSync.Status now = st != null ? st : cloud.status();
            w.notice = now.vaultNotice();
            String error = now.error();
            if (error != null || !now.connected()) {
                w.failed = I18n.t("recover.failed", error == null ? I18n.t("recover.notConnected") : error);
                w.phase = Phase.FAILED;
            } else {
                w.phase = Phase.SHOWN;
                reads.read(cloud, c.changed());
            }
            c.changed().run();
        });
    }

    private void retry(Form f, Context c, CloudSync cloud, Way w) {
        f.button("recover.retry", I18n.t("settings.vault.retry"), Tone.PLAIN, () -> round(c, cloud, w));
    }

    /** By the state the cloud's status says now: a round finding another state draws that one. */
    private void shown(Form f, Context c, CloudSync cloud, Way w) {
        CloudSync.Status st = cloud.status();
        switch (st.vault()) {
            case OPEN -> {
                came(f, true, w.notice);
                f.group(I18n.t("recover.signInsTitle"), I18n.t("recover.signingIn"));
                signIns.lines(f, c);
                MissingHereGroup.add(f, c, id(), cloud);
            }
            case NONE -> {
                came(f, false, w.notice);
                f.group(I18n.t("recover.noVaultTitle"), I18n.t("recover.noVault"));
                f.button("recover.again", I18n.t("recover.lookAgain"), Tone.PLAIN, () -> round(c, cloud, w));
            }
            case LOCKED -> locked(f, c, cloud, w, I18n.t("recover.locked"));
            case DECLINED -> locked(f, c, cloud, w, I18n.t("settings.vault.declined"));
            case REMOVED -> locked(f, c, cloud, w, I18n.t("settings.vault.removed"));
            case UNRECOGNIZED -> locked(f, c, cloud, w, I18n.t("settings.vault.unrecognized"));
            case MISSING -> {
                f.text("recover.missing", I18n.t("settings.vault.missing"), "", Tone.WARNING);
                f.text("recover.seeCloud", I18n.t("recover.seeCloud"), "", Tone.HELP);
            }
        }
    }

    /** What came, by part: one the round's notice says didn't open is marked so, never ticked. */
    private static void came(Form f, boolean open, CloudSync.@Nullable Notice notice) {
        CloudAccounts accounts = Core.cloudAccounts();
        f.group(I18n.t("recover.applied"), I18n.t("recover.appliedHelp"));
        int i = 0;
        for (CloudTexts.Came p : CloudTexts.came(open, accounts.settings(), accounts.media(), notice)) {
            f.text("recover.came." + i++, CloudTexts.cameLine(p), "", p.opened() ? Tone.OK : Tone.ERROR).a11y(CloudTexts.cameText(p));
        }
    }

    /** The vault there, not open here: why, and its ways in (as Nube → Bóveda asks for them); opened, another round. */
    private void locked(Form f, Context c, CloudSync cloud, Way w, String why) {
        f.text("recover.why", why, "", Tone.WARNING);
        reads.readIfStale(cloud, c.changed());
        VaultView v = reads.view();
        String unreadable = reads.unreadable();
        if (unreadable != null) {
            f.text("recover.unreadable", unreadable, "", Tone.WARNING);
            retry(f, c, cloud, w);
        } else if (v == null) {
            f.text("vault.reading", I18n.t("settings.vault.reading"), "", Tone.HELP);
        } else {
            f.group(I18n.t("settings.vault.title"));
            waysIn.add(f, c, new VaultUse(cloud, reads), v.ways(), round -> waitFor(c, cloud, w, round)); // the round opening asked
        }
    }
}
