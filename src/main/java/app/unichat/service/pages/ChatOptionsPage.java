package app.unichat.service.pages;

import app.unichat.api.SettingsPages;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.model.Chat;
import app.unichat.model.SaveKind;
import app.unichat.service.ChatService;
import app.unichat.service.Saving;
import app.unichat.service.Savings;
import app.unichat.service.TaskLines;
import app.unichat.support.Folders;
import app.unichat.support.I18n;
import app.unichat.support.Opening;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The open chat's own options ({@link SettingsPages#CHAT}), a sheet over the chat from the gear among its actions: what
 * of what arrives there is saved, each kind apart, for what others send and for what I send, the folder it goes to, going
 * back through its past, whether the profile shows its media, and, on a tab of its own behind a second "yes", leaving it.
 * Each window has its own tab and question; changes apply at once.
 */
final class ChatOptionsPage implements PageMaker {
    static final String ID = SettingsPages.CHAT;
    static final String TAB = "chat.tab";
    static final String GENERAL = "general";
    static final String DANGER = "danger";
    static final String SHOW_MEDIA = "chat.showMedia";
    static final String THEIRS = "chat.theirs";
    static final String MINE = "chat.mine";
    static final String MINE_OFF = "chat.mineOff";
    static final String FOLDER = "chat.folder";
    static final String GENERAL_FOLDER = "chat.folder.general";
    static final String OPEN_FOLDER = "chat.folder.open";
    static final String PAST = "chat.past";
    static final String PAST_WORKING = "chat.past.working";
    static final String PAST_STATE = "chat.past.state";
    /** Leaving, and once asked the safe answer: the same id, so the keyboard stays on it. */
    static final String LEAVE = "chat.leave";
    static final String LEAVE_YES = "chat.leave.yes";
    static final String SURE = "chat.leave.sure";

    /**
     * Where one window is on the page, for the chat it was on: its tab, and whether leaving was asked. Another chat open
     * under the sheet starts again on its General tab, nothing asked.
     */
    private record Where(String chatId, String tab, boolean asking) {
        static Where start(String chatId) { return new Where(chatId, GENERAL, false); }
    }

    private final Map<String, Where> where = new ConcurrentHashMap<>();
    /** What draws each window again while its past is gone through, heard while it shows the page (guarded by this). */
    private final Map<String, Heard> heard = new java.util.HashMap<>();

    private record Heard(Saving saving, Runnable listener) {}

    @Override public String id() { return ID; }

    @Override public String titleKey() { return "thread.chatOptions"; }

    @Override public boolean listed() { return false; }

    @Override
    public synchronized void left(String window) {
        where.remove(window);
        Heard h = heard.remove(window);
        if (h != null) h.saving().removeExploringListener(h.listener());
    }

    @Override
    public Drawn draw(Context c) {
        String chatId = c.place().place().chatId();
        Chat chat = chatId == null ? null : c.svc().chat(chatId);
        if (chat == null) {
            Form gone = new Form(ID, I18n.t("thread.chatOptions"));
            gone.text(I18n.t("menu.gone"), Tone.HELP);
            return gone.done();
        }
        Saving saving = Savings.of(c.svc());
        hear(c, saving);
        Where kept = where.get(c.window());
        Where w = kept != null && kept.chatId().equals(chat.id()) ? kept : Where.start(chat.id());
        Form f = new Form(ID, I18n.t("chatOptions.title", chat.title()));
        f.group("");
        f.choice(TAB, "", "", List.of(
                new Option(GENERAL, I18n.t("chatOptions.tabGeneral"), I18n.t("chatOptions.tabGeneral"), ""),
                new Option(DANGER, I18n.t("chatOptions.tabDanger"), I18n.t("chatOptions.tabDanger"), "")), w.tab(),
                tab -> where.put(c.window(), new Where(chat.id(), tab, false))).a11y(I18n.t("thread.chatOptions"));
        if (DANGER.equals(w.tab())) danger(f, c, chat, w);
        else general(f, c, chat, saving);
        return f.done();
    }

    /**
     * Heard once per window while it shows the page: going through the past draws it again as it goes. Only while its
     * place still has the page, checked with {@link #left} held off: a draw that overlaps the sheet closing adds nothing.
     */
    private synchronized void hear(Context c, Saving saving) {
        if (heard.containsKey(c.window()) || !ID.equals(c.place().place().sheet().page())) return;
        Runnable listener = c.changed();
        saving.addExploringListener(listener);
        heard.put(c.window(), new Heard(saving, listener));
    }

    private void general(Form f, Context c, Chat chat, Saving saving) {
        ChatService svc = c.svc();
        String id = chat.id();
        f.group(I18n.t("chatOptions.profileTitle"));
        f.toggle(SHOW_MEDIA, I18n.t("chatOptions.showMedia"), "", !svc.mediaHidden(id), on -> { var _ = svc.setMediaHidden(id, !on); });
        f.group(I18n.t("chatOptions.autoSaveTitle"), I18n.t("chatOptions.autoSaveHelp"));
        Set<SaveKind> theirs = svc.autoSaves(id, false);
        Set<SaveKind> mine = svc.autoSaves(id, true);
        boolean files = SaveKind.anyFile(theirs) || SaveKind.anyFile(mine);
        saves(f, THEIRS, I18n.t("chatOptions.autoSave"), svc, saving, chat, false, theirs, files);
        saves(f, MINE, I18n.t("chatOptions.autoSaveMine"), svc, saving, chat, true, mine, files);
        // What's sent saved and what I send not: one's own photos were left out without a word, and it looked broken.
        // Files, not the texts: those are kept on both sides by default.
        if (SaveKind.anyFile(theirs) && !SaveKind.anyFile(mine)) f.text(MINE_OFF, I18n.t("chatOptions.autoSaveMineOff"), "", Tone.WARNING);
        folder(f, c, chat, saving);
        past(f, c, id, saving, !theirs.isEmpty() || !mine.isEmpty());
    }

    /**
     * A switch and every kind under it, each read out with the switch's name (two "Fotos" would sound the same). On
     * starts with every kind and saves from now on; none chosen is off, so a kind is shown ticked while it's off. The
     * texts are on by default, so the switch is too: the first file kind ticked beside them saves from now on as well.
     * {@code files}: the chat saves files already (either side), so its mark of what was saved is kept where it is.
     */
    private static void saves(Form f, String id, String label, ChatService svc, Saving saving, Chat chat, boolean mine,
                              Set<SaveKind> saved, boolean files) {
        String chatId = chat.id();
        boolean on = !saved.isEmpty();
        f.toggle(id, label, "", on, now -> {
            if (now && !files) saving.startNow(chatId); // what's there already stays out
            var _ = svc.setAutoSave(chatId, mine, now ? EnumSet.copyOf(SaveKind.offered(chat)) : Set.of());
        });
        for (SaveKind k : SaveKind.offered(chat)) {
            String kind = I18n.t("chatOptions.kind." + k.name());
            f.toggle(id + "." + k.name(), kind, "", !on || saved.contains(k), now -> {
                Set<SaveKind> chosen = saved.isEmpty() ? EnumSet.noneOf(SaveKind.class) : EnumSet.copyOf(saved);
                if (now) chosen.add(k);
                else chosen.remove(k);
                if (!files && SaveKind.anyFile(chosen)) saving.startNow(chatId); // never the history
                var _ = svc.setAutoSave(chatId, mine, chosen);
            }).a11y(label + ": " + kind);
            if (!on) f.disabled();
        }
    }

    /** "Carpeta: ~/Downloads/Unichat/Familia", to change for this chat alone or bring back under the general one, and to open. */
    private void folder(Form f, Context c, Chat chat, Saving saving) {
        Path folder = saving.folder(chat);
        f.folder(FOLDER, I18n.t("chatOptions.folderTitle"), "", Folders.shown(folder), c.onThisDisk(),
                chosen -> moveTo(chosen, chat, c), () -> {
                    c.steps().begin(ID, new FolderStep(ID, Path.of(System.getProperty("user.home")), folder,
                            chosen -> moveTo(chosen, chat, c)));
                    return CompletableFuture.completedFuture("");
                }).a11y(I18n.t("chatOptions.folder", Folders.shown(folder)));
        if (saving.hasOwnFolder(chat.id())) {
            f.button(GENERAL_FOLDER, I18n.t("chatOptions.generalFolder"), Tone.PLAIN, () -> {
                moveTo(null, chat, c);
                return CompletableFuture.completedFuture("");
            });
        }
        f.button(OPEN_FOLDER, I18n.t("chatOptions.openFolder"), Tone.PLAIN, () -> {
            // Nothing has arrived yet: an empty folder to look at (Opening makes it).
            Opening.folder(Savings.of(c.svc()).folder(chat), () -> c.toast().accept(I18n.t("chatOptions.openFolderFailed")));
            return CompletableFuture.completedFuture("");
        });
    }

    /** The chat's folder moves to {@code folder} (null: under the general one), and the window hears what moved with it. */
    private static void moveTo(@Nullable Path folder, Chat chat, Context c) {
        FolderStep.moved(Savings.of(c.svc()).setOwn(chat, folder), c);
    }

    /**
     * "Lo anterior": going back through the chat's history to its beginning, saving the kinds chosen of what's still
     * there ({@link Saving#explore}); how far it got, and a way to stop it. Only while something is saved.
     */
    private static void past(Form f, Context c, String chatId, Saving saving, boolean saves) {
        f.group(I18n.t("chatOptions.pastTitle"), I18n.t("chatOptions.pastHelp"));
        Saving.Exploring e = saving.exploring(chatId);
        Saving.Now now = e.now();
        boolean stopping = e.running() && now != null && now.doing() == Saving.Doing.STOPPING;
        String label = I18n.t(stopping ? "chatOptions.pastStopping" : e.running() ? "chatOptions.pastStop"
                : e.start() ? "chatOptions.pastAgain" : "chatOptions.pastStart");
        f.button(PAST, label, Tone.PLAIN, () -> {
            if (saving.exploring(chatId).running()) saving.stopExploring(chatId);
            else saving.explore(chatId);
            return CompletableFuture.completedFuture("");
        });
        if (!saves || stopping) f.disabled();
        if (e.running()) f.progress(PAST_WORKING, I18n.t("chatOptions.pastRunning"), null);
        String state = TaskLines.pastState(e, c.clock().getZone()); // the task bar's words, on this computer's days
        if (!state.isEmpty()) f.text(PAST_STATE, state, "", Tone.PLAIN);
    }

    /**
     * Leaving the group or deleting the chat: here, behind its own tab and a second "yes", so it never happens by a stray
     * click. Asked, the safe answer comes first; yes closes the sheet and leaves.
     */
    private void danger(Form f, Context c, Chat chat, Where w) {
        String what = I18n.t(chat.group() ? "info.leaveGroup" : "info.deleteChat");
        f.group(what, I18n.t("chatOptions.dangerHelp"));
        if (!w.asking()) {
            f.button(LEAVE, what, Tone.DANGER, () -> {
                where.put(c.window(), new Where(chat.id(), DANGER, true));
                return CompletableFuture.completedFuture("");
            });
            return;
        }
        f.text(SURE, I18n.t("chatOptions.leaveSure"), "", Tone.PLAIN);
        f.button(LEAVE, I18n.t("folders.dialog.cancel"), Tone.PLAIN, () -> {
            where.put(c.window(), new Where(chat.id(), DANGER, false));
            return CompletableFuture.completedFuture("");
        });
        f.button(LEAVE_YES, I18n.t(chat.group() ? "chatOptions.leaveYesGroup" : "chatOptions.leaveYesChat"), Tone.DANGER, () -> {
            c.place().closeSheet(); // the sheet goes first: the chat it is over is leaving
            String title = chat.title();
            boolean group = chat.group();
            // The sheet is gone, so whatever happens is said as a toast: a leave that failed too.
            return c.svc().leaveChat(chat.id()).handle((v, e) -> {
                String failed = group ? "chatOptions.leaveFailedGroup" : "chatOptions.leaveFailedChat";
                c.toast().accept(e == null ? I18n.t("info.left", title) : I18n.t(failed, title, app.unichat.support.Errors.shown(e)));
                return "";
            });
        });
    }
}
