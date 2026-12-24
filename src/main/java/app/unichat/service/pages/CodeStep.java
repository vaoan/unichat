package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A recovery code, shown once (it is never kept, so it can't be shown again) as a {@code CODE} item each window copies,
 * saves or prints its own way; then two of its groups, chosen here, asked back, so the person is known to have kept it.
 * Stopped before, the vault keeps saying its code wasn't confirmed. Drawn alone, or inside the key's change.
 */
final class CodeStep implements Step {
    private final String pageId;
    private final VaultUse vault;
    private volatile String code; // "" once wiped: nothing of it outlives the step
    private final String before;
    private final int[] asked;
    private final Map<Integer, String> typed = new ConcurrentHashMap<>();
    private volatile boolean asking;
    private volatile boolean wrong;
    private volatile @Nullable String kept; // the line once it's noted kept; null before

    /**
     * @param before the line above the code ("a new code: the old one no longer opens it"), or ""
     * @param random what picks the groups asked back
     */
    CodeStep(String pageId, VaultUse vault, String code, String before, Random random) {
        this.pageId = pageId;
        this.vault = vault;
        this.code = code;
        this.before = before;
        this.asked = groups(vault.cloud().vault().codeGroups(), random);
    }

    /** Two different groups of {@code count}, from 1, in order. */
    static int[] groups(int count, Random random) {
        int first = 1 + random.nextInt(count);
        int second;
        do {
            second = 1 + random.nextInt(count);
        } while (second == first);
        int[] two = {first, second};
        Arrays.sort(two);
        return two;
    }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(pageId, I18n.t(asking ? "settings.vault.code.askTitle" : "settings.vault.code.title")).back();
        add(f, c, () -> c.steps().end(pageId));
        f.button("vault.cancel", I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            c.steps().end(pageId);
            vault.reads().read(vault.cloud(), c.changed()); // the code made, not kept: the page says so
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    /** Its items in {@code f}; {@code done} runs once the code is noted kept. */
    void add(Form f, Context c, Runnable done) {
        String line = kept;
        if (line != null) {
            f.text("vault.code.kept", line, "", Tone.OK);
            return;
        }
        if (!asking) {
            if (!before.isEmpty()) f.text("vault.code.before", before, "", Tone.PLAIN);
            f.code("vault.code", I18n.t("settings.vault.code.title"), I18n.t("settings.vault.code.help"), code,
                    I18n.t("settings.vault.code.file", code));
            f.button("vault.code.next", I18n.t("settings.vault.code.keptIt"), Tone.PRIMARY, () -> {
                asking = true;
                return CompletableFuture.completedFuture("");
            });
            return;
        }
        f.text("vault.code.ask", I18n.t("settings.vault.code.ask", asked[0], asked[1]), "", Tone.PLAIN);
        for (int g : asked) {
            f.field("vault.code.group." + g, I18n.t("settings.vault.code.group", g), "", "", I18n.t("settings.vault.code.group", g),
                    v -> typed.put(g, v));
        }
        if (wrong) f.text("vault.code.wrong", I18n.t("settings.vault.code.wrongGroups"), "", Tone.ERROR);
        f.button("vault.code.check", I18n.t("settings.vault.code.check"), Tone.PRIMARY, () -> check(c, done));
        f.button("vault.code.showAgain", I18n.t("settings.vault.code.showAgain"), Tone.PLAIN, () -> {
            asking = false;
            return CompletableFuture.completedFuture("");
        });
    }

    private CompletableFuture<String> check(Context c, Runnable done) {
        boolean both = Arrays.stream(asked).allMatch(g -> vault.cloud().vault().codeMatches(code, g, typed.get(g)));
        wrong = !both;
        if (!both) return CompletableFuture.completedFuture("");
        return vault.cloud().vault().codeKept().handle((ok, err) -> {
            if (err != null) throw VaultUse.failure(new IllegalStateException(I18n.t("settings.vault.code.keptFailed",
                    Errors.message(Errors.unwrap(err)))));
            kept = I18n.t("settings.vault.code.keptLine");
            done.run();
            vault.reads().read(vault.cloud(), c.changed());
            return "";
        });
    }

    /** The groups asked back (tests). */
    int[] asked() { return asked.clone(); }

    @Override
    public void wipe() {
        typed.clear();
        code = "";
    }

    /** Nothing of the code in a log. */
    @Override
    public String toString() { return "CodeStep[…]"; }
}
