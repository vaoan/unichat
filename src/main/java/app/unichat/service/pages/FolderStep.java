package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.Folders;
import app.unichat.support.I18n;
import app.unichat.support.PathParts;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The core's folder picker, for a window that has no dialog of its own (the web): the folder it is in, up, one button
 * per folder in it and "choose". It never lists nor takes a folder outside the person's home: every path is its real
 * one, so a link out of the home is left out, and a folder's button is only what it listed.
 */
final class FolderStep implements Step {
    /** Each folder's button id is this and its name. */
    static final String OPEN = "folder.open.";
    /** The most folders listed. */
    static final int MOST = 200;

    private final String pageId;
    private final Path home;
    private final Consumer<Path> chosen;
    private volatile Path current;

    /** Starts at {@code start} (the home, when it isn't in it); {@code chosen} hears the folder chosen. */
    FolderStep(String pageId, Path home, Path start, Consumer<Path> chosen) {
        this.pageId = pageId;
        this.home = real(home);
        this.chosen = chosen;
        Path s = real(start);
        this.current = s.startsWith(this.home) ? s : this.home;
    }

    /** A save folder chosen is moving ({@code moving}: how many files went with it): the window hears what moved, or why nothing could. */
    static void moved(CompletableFuture<Integer> moving, Context c) {
        var _ = moving.whenComplete((moved, err) -> {
            String said = app.unichat.service.FolderMoveWords.of(moved, err);
            if (said != null) c.toast().accept(said);
            c.changed().run();
        });
    }

    @Override
    public Drawn draw(Context c) {
        Path here = current;
        Form f = new Form(pageId, I18n.t("folder.title")).back();
        f.text("folder.where", Folders.shown(here), "", Tone.PLAIN);
        f.button("folder.up", I18n.t("folder.up"), Tone.PLAIN, () -> {
            Path parent = here.getParent();
            if (parent != null && parent.startsWith(home)) current = parent;
            return CompletableFuture.completedFuture("");
        });
        if (here.equals(home)) f.disabled();
        List<Path> inside = inside(here);
        for (Path sub : inside.subList(0, Math.min(MOST, inside.size()))) {
            f.button(OPEN + PathParts.name(sub), PathParts.name(sub), Tone.PLAIN, () -> {
                current = sub;
                return CompletableFuture.completedFuture("");
            });
        }
        if (inside.size() > MOST) f.text("folder.more", I18n.n("folder.more", inside.size() - MOST), "", Tone.HELP);
        f.button("folder.choose", I18n.t("folder.choose"), Tone.PRIMARY, () -> {
            c.steps().end(pageId);
            chosen.accept(here);
            return CompletableFuture.completedFuture("");
        });
        return f.done();
    }

    /** The folders in {@code dir} that are in the home, by their real paths, without hidden ones, by name. */
    private List<Path> inside(Path dir) {
        List<Path> found = new ArrayList<>();
        try (DirectoryStream<Path> all = Files.newDirectoryStream(dir)) {
            for (Path p : all) {
                if (PathParts.name(p).startsWith(".") || !Files.isDirectory(p) || Files.isHidden(p)) continue;
                Path r = real(p);
                if (r.startsWith(home) && dir.equals(r.getParent())) found.add(r);
            }
        } catch (IOException e) {
            return List.of(); // a folder that can't be read lists nothing
        }
        found.sort(Comparator.comparing(PathParts::name, String.CASE_INSENSITIVE_ORDER));
        return found;
    }

    private static Path real(Path p) {
        try {
            return p.toRealPath();
        } catch (IOException e) {
            return p.toAbsolutePath().normalize();
        }
    }
}
