package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The core's folder picker, for a window that has none: inside the person's home, never out of it. */
class FolderStepTest {
    @TempDir
    Path home;
    @TempDir
    Path outside;

    private static List<String> folders(Drawn d) {
        return d.page().groups().stream().flatMap(g -> g.items().stream())
                .filter(i -> i.id().startsWith(FolderStep.OPEN)).map(Item::label).toList();
    }

    @Test
    void itListsTheSubfoldersSortedAndGoesUp() throws Exception {
        Path real = home.toRealPath();
        Files.createDirectories(real.resolve("b"));
        Files.createDirectories(real.resolve("a").resolve("inner"));
        Files.createDirectories(real.resolve(".hidden"));
        Files.writeString(real.resolve("file.txt"), "not a folder");
        CompletableFuture<Path> chosen = new CompletableFuture<>();
        FolderStep step = new FolderStep("networks", real, real, chosen::complete);
        Context c = Contexts.plain();
        Drawn d = step.draw(c);
        assertEquals(List.of("a", "b"), folders(d), "sorted, no hidden ones, no files");
        assertEquals(Kind.TEXT, d.item("folder.where").kind());
        d.press(FolderStep.OPEN + "a", "").get();
        assertEquals(List.of("inner"), folders(step.draw(c)));
        step.draw(c).press("folder.up", "").get();
        assertEquals(List.of("a", "b"), folders(step.draw(c)));
        step.draw(c).press(FolderStep.OPEN + "b", "").get();
        step.draw(c).press("folder.choose", "").get();
        assertEquals(real.resolve("b"), chosen.get());
    }

    @Test
    void manyFoldersAreCutAndSaySo() throws Exception {
        Path real = home.toRealPath();
        for (int i = 0; i < FolderStep.MOST + 5; i++) Files.createDirectories(real.resolve(String.format(java.util.Locale.ROOT, "f%03d", i)));
        Drawn d = new FolderStep("networks", real, real, p -> { }).draw(Contexts.plain());
        assertEquals(FolderStep.MOST, folders(d).size());
        assertEquals(I18n.n("folder.more", 5), d.item("folder.more").label());
    }

    @Test
    void nothingOutsideTheHomeIsListedOrChosen() throws Exception {
        Path real = home.toRealPath();
        Files.createDirectories(real.resolve("inside"));
        Files.createSymbolicLink(real.resolve("link-out"), outside.toRealPath());
        FolderStep step = new FolderStep("networks", real, real, p -> { });
        Context c = Contexts.plain();
        assertEquals(List.of("inside"), folders(step.draw(c)), "a link out of the home isn't listed");
        assertFalse(step.draw(c).item("folder.up").enabled(), "up from the home stays there");
        assertThrows(IllegalStateException.class, () -> step.draw(c).press(FolderStep.OPEN + "../../etc", ""));
        assertThrows(IllegalStateException.class, () -> step.draw(c).press(FolderStep.OPEN + "link-out", ""));
        FolderStep fromOutside = new FolderStep("networks", real, outside.toRealPath(), p -> { });
        assertEquals(step.draw(c).item("folder.where").label(), fromOutside.draw(c).item("folder.where").label(),
                "a start outside the home is the home");
        assertEquals(java.util.Objects.requireNonNull(I18n.t("folder.title")), fromOutside.draw(c).page().title());
    }
}
