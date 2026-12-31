package app.unichat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.TreeSet;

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

    /** The computer's side of notices (tray, menu-bar helper, badge, screen-away) is the core's: it never needs a window. */
    @Test
    void deskHasNoWindowInIt() {
        noClasses().that().resideInAPackage("app.unichat.desk..")
                .should().dependOnClassesThat().resideInAnyPackage("javafx..", "app.unichat.ui..").check(APP);
    }

    /**
     * The tray, the menu-bar helper, system notices and the badge are the core's, which goes on with no window: a window
     * never reaches them (it asks the core). The one program (root: {@code UnichatApp} in one program) may hold them.
     */
    @Test
    void theUiNeverReachesTheComputersSide() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().dependOnClassesThat().resideInAPackage("app.unichat.desk..").check(APP);
    }

    /** What the core keeps to itself ({@code api.CoreOnly}: prompts, the style, the raw stores) is never a window's. */
    @Test
    void theUiNeverReachesTheCoresOwnRoles() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().dependOnClassesThat().areAnnotatedWith(app.unichat.api.CoreOnly.class).check(APP);
    }

    /** An order is a decision: the core gives every list in the order it's drawn. */
    @Test
    void theUiNeverSorts() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().callMethod(java.util.List.class, "sort", java.util.Comparator.class)
                .orShould().callMethod(java.util.Collections.class, "sort", java.util.List.class)
                .orShould().callMethod(java.util.Collections.class, "sort", java.util.List.class, java.util.Comparator.class)
                .orShould().callMethod(java.util.stream.Stream.class, "sorted")
                .orShould().callMethod(java.util.stream.Stream.class, "sorted", java.util.Comparator.class)
                .orShould().callMethod(java.util.Arrays.class, "sort", Object[].class)
                .check(APP);
    }

    /**
     * A player plays through {@code MediaPlayers.play} only, never by itself (autoplay): letGo disposes one paused or
     * ready at once unless a play is on its way, and only that knows; a PLAYING after its dispose started JavaFX's timer
     * on a player gone ("this.gstMedia is null").
     */
    @Test
    void aMediaPlayerPlaysOnlyThroughMediaPlayers() {
        noClasses().that().doNotHaveFullyQualifiedName("app.unichat.ui.media.MediaPlayers")
                .should().callMethod(javafx.scene.media.MediaPlayer.class, "play")
                .orShould().callMethod(javafx.scene.media.MediaPlayer.class, "setAutoPlay", boolean.class)
                .check(APP);
    }

    /** When something happens is the core's (its {@code Later}): a window keeps no timer thread of its own. */
    @Test
    void theUiKeepsNoTimerOfItsOwn() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().dependOnClassesThat().belongToAnyOf(java.util.Timer.class, java.util.concurrent.ScheduledExecutorService.class,
                        java.util.concurrent.ScheduledThreadPoolExecutor.class).check(APP);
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

    @Test
    void theBoundarysRolesKnowOnlyTheModelAndTheUtilities() {
        noClasses().that().resideInAPackage("app.unichat.api..")
                .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage("app.unichat..")
                        .and(JavaClass.Predicates.resideOutsideOfPackages("app.unichat.api..", "app.unichat.model..", "app.unichat.support..")))
                .check(APP);
    }

    /** The wire carries the boundary's roles and nothing else of the core: a window on it sees what this one sees. */
    @Test
    void theWireKnowsOnlyTheBoundary() {
        noClasses().that().resideInAPackage("app.unichat.wire..")
                .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage("app.unichat..")
                        .and(JavaClass.Predicates.resideOutsideOfPackages("app.unichat.wire..", "app.unichat.api..", "app.unichat.service..",
                                "app.unichat.model..", "app.unichat.support..")))
                .check(APP);
    }

    @Test
    void theMediaCodecsKnowOnlyTheUtilitiesAndSettings() {
        noClasses().that().resideInAPackage("app.unichat.codec..")
                .should().dependOnClassesThat(JavaClass.Predicates.resideInAPackage("app.unichat..")
                        .and(JavaClass.Predicates.resideOutsideOfPackages("app.unichat.codec..", "app.unichat.support..", "app.unichat.settings..")))
                .check(APP);
    }

    /**
     * The UI reaches the core only through the boundary's roles ({@code api}), the service, the model, the media codecs
     * and the utilities (docs/ARCHITECTURE.md, "The boundary"): another window can take its place. Read from the
     * bytecode, so a fully qualified name counts as much as an import.
     */
    @Test
    void theUiReachesTheCoreOnlyThroughItsRoles() {
        Set<String> reaches = new TreeSet<>();
        APP.stream().filter(c -> inUi(c.getPackageName())).forEach(c -> c.getDirectDependenciesFromSelf().stream()
                .map(d -> d.getTargetClass().getBaseComponentType())
                .filter(t -> inCore(t.getPackageName()))
                .forEach(t -> reaches.add(top(c) + " -> " + top(t))));
        assertTrue(reaches.isEmpty(), "A reach of the UI into the core: go through a role in api\n" + String.join("\n", reaches));
    }

    /**
     * A chat's options, marks and leaving are the core's to change (its menus' {@code act}, its pages): a window that
     * toggled {@code svc.setMuted(id, !c.muted())} decided from what it drew, where no other window could (the info panel,
     * the chat's options, the header's star).
     */
    @Test
    void theUiNeverChangesAChatsPreferencesItself() {
        Set<String> changes = Set.of("markRead", "setMarkedUnread", "setFavorite", "setLowPriority", "setAutoSave", "setMediaHidden",
                "setArchived", "setMuted", "setPinned", "setReminder", "leaveChat", "adoptPreferences");
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe("a chat's preferences changed",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> call.getTarget().getOwner()
                                .isAssignableTo(app.unichat.service.ChatPreferences.class) && changes.contains(call.getTarget().getName())))
                .because("what a chat offers and does is the core's: ChatList.menu/act, ChatList.info, SettingsPages")
                .check(APP);
    }

    /** Whether a member, a reaction or a message is the person's own is the core's to say ("Tú", a pill pressed). */
    @Test
    void theUiNeverAsksWhoThePersonIs() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe("the person's own id asked",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> call.getTarget().getName().equals("myUserId")))
                .because("ChatList.info says \"you\", Timeline.react and the pills say what's the person's (the final review)")
                .check(APP);
    }

    /**
     * A window's message is a copy (one over the wire has only that): what a message says and how it went, the core
     * changes and tells; what media that isn't a message is (a library tile, a link's player) the core describes too
     * ({@code Picks.media}, {@code Picks.Tile.picture}, {@code MediaSource.linkMessage}).
     */
    @Test
    void theUiNeverChangesAMessage() {
        Set<String> says = Set.of("setStatus", "setBody", "setEdited", "setDeleted", "markDeleted", "addReaction", "removeReaction",
                "setReactionName", "setReplyToId", "setHtml", "setHtmlText", "setLinkPreviews", "setButtons", "setExternalUrl",
                "setType", "setMediaUrl", "setMimeType", "setSize", "setFileSize", "setFileName", "setMediaInfo");
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe("a message changed",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> call.getTarget().getOwner()
                                .isAssignableTo(app.unichat.model.Message.class)
                                && says.contains(call.getTarget().getName())))
                .because("the core's message changes and every window is told (Timeline.onChanged); a snapshot's too (WindowViews.demos)")
                .check(APP);
    }

    /** A window draws the core's messages; media that isn't one (a sticker's tile, a link's sound) the core describes as one. */
    @Test
    void theUiNeverMakesAMessage() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().callConstructorWhere(com.tngtech.archunit.base.DescribedPredicate.describe("a message made",
                        (com.tngtech.archunit.core.domain.JavaConstructorCall call) -> call.getTarget().getOwner()
                                .isEquivalentTo(app.unichat.model.Message.class)))
                .because("the media rules are the core's, one copy (MediaStandIns, Message.mayBeAnimated/isVoiceNote)")
                .check(APP);
    }

    /**
     * Dates and times are said by the core, in its zone (its clock, {@code WindowViews.CLOCK}): a window formatting its own,
     * in its computer's zone, would disagree with the core's times beside them, and a window elsewhere with every other.
     */
    @Test
    void theUiNeverSaysADateItself() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe("a zone or date format of its own",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> {
                            String owner = call.getTarget().getOwner().getName();
                            String name = call.getTarget().getName();
                            return (owner.equals("java.time.ZoneId") && name.equals("systemDefault"))
                                    || (owner.equals("java.time.format.DateTimeFormatter") && name.startsWith("of"))
                                    || (Set.of("java.time.LocalDate", "java.time.LocalDateTime", "java.time.ZonedDateTime").contains(owner) && name.equals("now"));
                        }))
                .because("the core gives the texts (Timeline.Look.time, DayRow.label, Saving.versions, Forwards.captureFooter, MediaSource.saveName)")
                .check(APP);
    }

    /** What the sticker and GIF tabs hold, in what order and how each tile is said, is the core's ({@code Picks.stickerTab}, {@code gifTab}, {@code favoritesTab}). */
    @Test
    void theUiNeverOrdersTheMediaLibrary() {
        noClasses().that().resideInAPackage("app.unichat.ui..")
                .should().callMethodWhere(com.tngtech.archunit.base.DescribedPredicate.describe("the library's favourites or recents read",
                        (com.tngtech.archunit.core.domain.JavaMethodCall call) -> call.getTarget().getOwner().isAssignableTo(app.unichat.api.Picks.class)
                                && Set.of("favorites", "recents").contains(call.getTarget().getName())))
                .because("the tabs only draw the core's MediaTab (the final review)")
                .check(APP);
    }

    /**
     * Every list cell of the window draws as drawing ({@code support.Drawing.run}), so a call to the core from it is caught
     * over the wire (OverTheWire fails the test): a cell asked the core while drawing, and a slow core froze the window
     * for a minute (2026-12-30).
     */
    @Test
    void everyCellOfTheWindowDrawsAsDrawing() {
        java.util.List<String> unmarked = new java.util.ArrayList<>();
        for (JavaClass c : APP) {
            if (!inUi(c.getPackageName()) || !c.isAssignableTo(javafx.scene.control.Cell.class)) continue;
            for (com.tngtech.archunit.core.domain.JavaMethod m : c.getMethods()) {
                // Not the bridge a generic cell's compiler adds: it only calls the method itself.
                if (!m.getName().equals("updateItem") || m.getModifiers().contains(com.tngtech.archunit.core.domain.JavaModifier.BRIDGE)) continue;
                boolean marked = m.getMethodCallsFromSelf().stream().anyMatch(call -> call.getTarget().getName().equals("run")
                        && call.getTarget().getOwner().isEquivalentTo(app.unichat.support.Drawing.class));
                if (!marked) unmarked.add(c.getName());
            }
        }
        org.junit.jupiter.api.Assertions.assertEquals(java.util.List.of(), unmarked, "each updateItem runs its drawing in Drawing.run (ui/CLAUDE.md)");
    }

    private static boolean inUi(String pkg) {
        return pkg.equals(ROOT + ".ui") || pkg.startsWith(ROOT + ".ui.");
    }

    /**
     * The core: what's under the root but not the UI, the boundary's roles ({@code api}), the media codecs both sides use,
     * the service API, the model or the utilities. {@code desk} is the core's too, and never the UI's
     * ({@link #theUiNeverReachesTheComputersSide}).
     */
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
