package app.unichat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/** The package rules of docs/ARCHITECTURE.md. A failure here means a new dependency broke a layer, not a flaky test. */
class ArchitectureTest {
    private static final JavaClasses APP = new ClassFileImporter() // NOPMD: LooseCoupling, ArchUnit's own type for what it imported
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages("app.unichat");

    private static final String ROOT = "app.unichat";

    @Test
    void packagesHaveNoCycles() {
        slices().matching("app.unichat.(*)..").should().beFreeOfCycles().check(APP);
    }

    @Test
    void onlyTheEntryPointIsAtTheRoot() {
        noClasses().that().resideOutsideOfPackage(ROOT)
                .should().dependOnClassesThat().resideInAPackage(ROOT).check(APP);
    }

    @Test
    void javaFxStaysInTheUi() {
        noClasses().that().resideOutsideOfPackages("..ui..", ROOT)
                .should().dependOnClassesThat().resideInAnyPackage("javafx..").check(APP);
    }

    @Test
    void nothingBelowTheUiKnowsTheUi() {
        noClasses().that().resideOutsideOfPackages("..ui..", ROOT)
                .should().dependOnClassesThat().resideInAPackage("..ui..").check(APP);
    }

    @Test
    void theUiTalksToChatServiceNotToMatrix() {
        noClasses().that().resideInAPackage("..ui..")
                .should().dependOnClassesThat().resideInAPackage("..matrix..").check(APP);
    }

    @Test
    void theServiceApiDoesNotKnowItsImplementation() {
        noClasses().that().resideInAPackage("..service..")
                .should().dependOnClassesThat().resideInAnyPackage("..matrix..", "..server..").check(APP);
    }

    @Test
    void theLocalServerDoesNotKnowChats() {
        noClasses().that().resideInAPackage("..server..")
                .should().dependOnClassesThat().resideInAnyPackage("..matrix..", "..service..", "..model..").check(APP);
    }

    @Test
    void matrixAndTheLocalServerShareOnlyTheBridgePackage() {
        noClasses().that().resideInAPackage("..matrix..")
                .should().dependOnClassesThat().resideInAPackage("..server..").check(APP);
    }

    @Test
    void theUpdateCheckKnowsOnlySettings() {
        noClasses().that().resideInAPackage("..update..")
                .should().dependOnClassesThat().resideInAnyPackage("..model..", "..service..", "..matrix..", "..server..", "..login..", "..bridge..")
                .check(APP);
    }

    @Test
    void savingEverythingAChatReceivesDoesntKnowMatrixNorTheUi() {
        noClasses().that().resideInAPackage("..autosave..")
                .should().dependOnClassesThat().resideInAnyPackage("..matrix..", "..server..", "..login..", "..bridge..",
                        "..stt..", "..assist..", "..gif..", "..update..", "..voice..", "..links..", "..cloak..")
                .check(APP);
    }

    @Test
    void theCloudKnowsOnlySettings() {
        noClasses().that().resideInAPackage("..cloud..")
                .should().dependOnClassesThat().resideInAnyPackage("..model..", "..service..", "..matrix..", "..server..",
                        "..login..", "..bridge..", "..stt..", "..assist..", "..gif..", "..update..", "..video..", "..voice..",
                        "..links..", "..cloak..", "..autosave..", "..ui..")
                .check(APP);
    }

    @Test
    void imageProtectionKnowsOnlySettings() {
        noClasses().that().resideInAPackage("..cloak..")
                .should().dependOnClassesThat().resideInAnyPackage("..model..", "..service..", "..matrix..", "..server..",
                        "..login..", "..bridge..", "..stt..", "..assist..", "..gif..", "..update..", "..video..", "..voice..",
                        "..links..")
                .check(APP);
    }

    @Test
    void theBaseLayersStayAtTheBottom() {
        noClasses().that().resideInAnyPackage("..model..", "..support..", "..bridge..")
                .should().dependOnClassesThat().resideInAnyPackage("..settings..", "..service..", "..matrix..", "..server..", "..login..", "..stt..", "..assist..", "..gif..", "..update..", "..cloak..", "..autosave..")
                .check(APP);
        // The preferences package, not the settings window (ui.settings), which is UI and may use them all.
        noClasses().that().resideInAPackage("app.unichat.settings..")
                .should().dependOnClassesThat().resideInAnyPackage("..model..", "..service..", "..matrix..", "..server..", "..login..", "..stt..", "..gif..", "..update..", "..cloak..", "..autosave..")
                .check(APP);
    }

    /**
     * The UI reaches the core only through {@code service}: every class of the core it still names is listed in
     * {@code ui-reaches.txt}, which can only shrink (docs/ARCHITECTURE.md, "The boundary"). Read from the bytecode, so a
     * fully qualified name counts as much as an import.
     */
    @Test
    void theBoundarysRolesKnowOnlyTheModelAndTheUtilities() {
        noClasses().that().resideInAPackage("app.unichat.api..")
                .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage("app.unichat..")
                        .and(JavaClass.Predicates.resideOutsideOfPackages("app.unichat.api..", "app.unichat.model..", "app.unichat.support..")))
                .check(APP);
    }

    @Test
    void theMediaCodecsKnowOnlyTheUtilitiesAndSettings() {
        noClasses().that().resideInAPackage("app.unichat.codec..")
                .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage("app.unichat..")
                        .and(JavaClass.Predicates.resideOutsideOfPackages("app.unichat.codec..", "app.unichat.support..", "app.unichat.settings..")))
                .check(APP);
    }

    @Test
    void theUiReachesTheCoreOnlyThroughTheServiceOrItsListedDebt() throws IOException {
        Set<String> now = new TreeSet<>();
        APP.stream().filter(c -> inUi(c.getPackageName())).forEach(c -> c.getDirectDependenciesFromSelf().stream()
                .map(d -> d.getTargetClass().getBaseComponentType())
                .filter(t -> inCore(t.getPackageName()))
                .forEach(t -> now.add(top(c) + " -> " + top(t))));
        Set<String> listed;
        try (InputStream in = Objects.requireNonNull(ArchitectureTest.class.getResourceAsStream("ui-reaches.txt"), "ui-reaches.txt")) {
            listed = Arrays.stream(new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n"))
                    .map(String::strip).filter(l -> !l.isEmpty()).collect(Collectors.toCollection(TreeSet::new));
        }
        Set<String> added = new TreeSet<>(now);
        added.removeAll(listed);
        Set<String> gone = new TreeSet<>(listed);
        gone.removeAll(now);
        assertTrue(added.isEmpty() && gone.isEmpty(),
                (added.isEmpty() ? "" : "A new reach of the UI into the core: go through a service role\n" + String.join("\n", added) + "\n")
                        + (gone.isEmpty() ? "" : "Gone: take it off ui-reaches.txt\n" + String.join("\n", gone)));
    }

    private static boolean inUi(String pkg) {
        return pkg.equals(ROOT + ".ui") || pkg.startsWith(ROOT + ".ui.");
    }

    /** The core: what's under the root but not the UI, the boundary's roles ({@code api}), the media codecs both sides use, the service API, the model or the utilities. */
    private static boolean inCore(String pkg) {
        if (!pkg.startsWith(ROOT + ".")) return false;
        String first = pkg.substring(ROOT.length() + 1).split("\\.")[0];
        return !Set.of("ui", "api", "codec", "service", "model", "support").contains(first);
    }

    /** A class's top-level class, without the root: {@code cloud.Cloud} for {@code app.unichat.cloud.Cloud$Account}. */
    private static String top(JavaClass c) {
        String name = c.getName();
        int nested = name.indexOf('$');
        return (nested < 0 ? name : name.substring(0, nested)).substring(ROOT.length() + 1);
    }
}
