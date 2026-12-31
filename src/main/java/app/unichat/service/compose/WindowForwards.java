package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.Forwards;
import app.unichat.model.Chat;
import app.unichat.model.FileNames;
import app.unichat.model.Message;
import app.unichat.service.ChatFilter;
import app.unichat.service.ChatService;
import app.unichat.service.FileSendings;
import app.unichat.service.Forwarding;
import app.unichat.service.SendAs;
import app.unichat.service.Toasts;
import app.unichat.service.UploadQueue;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** One window's {@link Forwards}: its sheets' questions and choices, said to it; the forward going is the session's. */
final class WindowForwards implements Forwards {
    static final String WHO = "who";
    static final String WHERE = "where";
    static final String WHEN = "when";
    static final String GIFS = "gifs";
    /** How much of the first message the delete question quotes. */
    static final int QUOTE = 60;

    private final ChatService svc;
    private final String window;
    private final Toasts toasts;
    private final ForwardJobs jobs;
    private final Executor work;
    private volatile @Nullable Runnable listener;

    WindowForwards(ChatService svc, String window, Toasts toasts, ForwardJobs jobs, Executor work) {
        this.svc = svc;
        this.window = window;
        this.toasts = toasts;
        this.jobs = jobs;
        this.work = work;
    }

    /** {@code ids} of {@code chatId}, in the order given; those not there are left out. */
    private List<Message> messages(String chatId, List<String> ids) {
        List<Message> all = svc.messages(chatId);
        List<Message> out = new ArrayList<>();
        for (String id : ids) for (Message m : all) if (m.id().equals(id)) out.add(m);
        return out;
    }

    @Override
    public ForwardSheet forwardSheet(String chatId, List<String> messageIds) {
        List<Message> ms = messages(chatId, messageIds);
        ForwardNote saved = ForwardNote.saved();
        List<Option> says = List.of(new Option(WHO, I18n.t("forward.sayWho"), saved.who()),
                new Option(WHERE, I18n.t("forward.sayWhere"), saved.where()), new Option(WHEN, I18n.t("forward.sayWhen"), saved.when()));
        Option gifs = ms.stream().anyMatch(Core.gifConversion()::is) ? new Option(GIFS, I18n.t("forward.gifs"), Core.gifConversion().on()) : null;
        return new ForwardSheet(I18n.n("forward.title", ms.size()), I18n.t("forward.search"), I18n.t("forward.say"), says, gifs,
                I18n.t("forward.send"), I18n.t("folders.dialog.cancel"));
    }

    @Override
    public List<Target> targets(String query) {
        List<Target> out = new ArrayList<>();
        boolean badges = Core.preferences().showNetworkBadges();
        for (Chat c : ChatFilter.writable(svc.chats(), query, false)) {
            String net = c.network().displayName();
            out.add(new Target(c.id(), c.title(), net, I18n.t("forward.chatChosen", c.title(), net), I18n.t("forward.chatNotChosen", c.title(), net),
                    app.unichat.api.ChatList.Picture.of(c.title(), c.id(), c.avatarUrl(), c.network(), badges)));
        }
        return List.copyOf(out);
    }

    @Override
    public String chosen(int count) {
        return count <= 0 ? I18n.t("forward.noneChosen") : I18n.n("forward.chosen", count);
    }

    private static ForwardNote note(List<String> says) {
        return new ForwardNote(says.contains(WHO), says.contains(WHERE), says.contains(WHEN));
    }

    @Override
    public String preview(String chatId, List<String> messageIds, List<String> says) {
        List<Message> ms = messages(chatId, messageIds);
        Chat from = svc.chat(chatId);
        String line = ms.isEmpty() || from == null ? null : note(says).of(ms.getFirst(), from, ZoneId.systemDefault());
        return line == null ? I18n.t("forward.saysNothing") : I18n.t("forward.willSay", line);
    }

    @Override
    public void forward(String chatId, List<String> messageIds, List<String> to, List<String> says) {
        List<Message> ms = messages(chatId, messageIds);
        Chat from = svc.chat(chatId);
        List<String> into = writable(to);
        if (ms.isEmpty() || from == null || into.isEmpty()) return;
        ForwardNote note = note(says);
        ZoneId zone = ZoneId.systemDefault();
        jobs.follow(Forwarding.send(svc, ms, into, m -> note.of(m, from, zone), says.contains(GIFS)));
    }

    @Override public Going going() { return jobs.going(); }

    @Override public void stopGoing() { jobs.stop(); }

    @Override public void closeGoing() { jobs.close(); }

    @Override
    public Question deleteFirst(String chatId, List<String> messageIds) {
        List<Message> ms = messages(chatId, messageIds);
        return new Question(I18n.n("delete.title", ms.size()), ms.isEmpty() ? "" : preview(ms), I18n.t("delete.next"),
                I18n.t("folders.dialog.cancel"));
    }

    @Override
    public Question deleteSure(String chatId, List<String> messageIds) {
        Chat c = svc.chat(chatId);
        return new Question(I18n.t("delete.sure"), I18n.n("delete.sureText", messages(chatId, messageIds).size(), c == null ? "" : c.title()),
                I18n.t("delete.yes"), I18n.t("folders.dialog.cancel"));
    }

    /** The first message quoted (its text, else its file's name), and how many more go with it. */
    static String preview(List<Message> messages) {
        Message m = messages.getFirst();
        String body = m.body();
        String name = m.fileName();
        String text = body == null || body.isBlank() ? name == null ? "" : name : body;
        text = text.strip().replaceAll("\\s+", " ");
        text = app.unichat.support.Lines.cut(text, QUOTE);
        String quote = I18n.t("delete.preview", text);
        return messages.size() == 1 ? quote : I18n.t("delete.previewMore", quote, messages.size() - 1);
    }

    @Override
    public CompletableFuture<Void> delete(String chatId, List<String> messageIds) {
        List<Message> ms = messages(chatId, messageIds);
        if (ms.isEmpty()) return CompletableFuture.completedFuture(null);
        CompletableFuture<Integer> failed = CompletableFuture.completedFuture(0);
        for (Message m : ms) failed = failed.thenCompose(n -> svc.deleteMessage(chatId, m.id()).handle((v, e) -> e == null ? n : n + 1));
        return failed.thenAccept(n -> toasts.tell(window, n == 0 ? I18n.n("delete.done", ms.size()) : I18n.n("delete.failed", n)));
    }

    /** Where what's made for sending goes (swept after a day): a folder for each capture. */
    private static Path sending() throws IOException {
        Path root = Core.preferences().dir().resolve("cache").resolve("sending");
        app.unichat.support.Folders.deleteOlderThan(root, java.time.Duration.ofDays(1)); // also when no photo is sent
        return Files.createDirectories(root.resolve("capture-" + System.nanoTime()));
    }

    /**
     * Of {@code to}, the chats {@link #targets} would offer, in order: never a bridge's bot chat (where every message runs
     * as a command) nor a space (a server or forum holds chats, it isn't one).
     */
    private List<String> writable(List<String> to) {
        java.util.Set<String> offered = new java.util.HashSet<>();
        for (Chat c : ChatFilter.writable(svc.chats(), "", false)) offered.add(c.id());
        return to.stream().filter(offered::contains).distinct().toList();
    }

    /** What a PNG file starts with. */
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    private static boolean png(byte[] b) {
        return b.length >= PNG.length && java.util.Arrays.equals(b, 0, PNG.length, PNG, 0, PNG.length);
    }

    @Override
    public CompletableFuture<List<Path>> captureFiles(String chatId, List<byte[]> pictures) {
        return write(chatId, pictures, null);
    }

    @Override
    public String captureFooter() {
        return footer(app.unichat.service.WindowViews.CLOCK.instant(), app.unichat.service.WindowViews.CLOCK.getZone());
    }

    /** A capture's footer made {@code at}, said in {@code zone} and the language in use. */
    static String footer(java.time.Instant at, ZoneId zone) {
        return I18n.t("capture.footer", app.unichat.support.Formats.dateTime(at, zone));
    }

    @Override
    public CompletableFuture<List<Path>> saveCapture(String chatId, List<byte[]> pictures, Path folder) {
        return write(chatId, pictures, folder);
    }

    private CompletableFuture<List<Path>> write(String chatId, List<byte[]> pictures, @Nullable Path folder) {
        if (pictures.stream().anyMatch(b -> !png(b))) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(I18n.t("capture.notPictures")));
        }
        Chat c = svc.chat(chatId);
        String base = I18n.t("capture.fileName", FileNames.folder(c == null ? "" : c.title()), LocalDate.now(ZoneId.systemDefault()));
        List<byte[]> now = List.copyOf(pictures);
        return CompletableFuture.supplyAsync(() -> {
            try {
                Path into = folder != null ? folder : sending();
                List<Path> out = new ArrayList<>();
                for (int i = 0; i < now.size(); i++) {
                    Path f = FileNames.free(into, base + (now.size() > 1 ? " (" + (i + 1) + ")" : "") + ".png");
                    Files.write(f, now.get(i), java.nio.file.StandardOpenOption.CREATE_NEW);
                    out.add(f);
                }
                return List.copyOf(out);
            } catch (IOException e) {
                throw new UncheckedIOException(FileFailures.unnamed(e));
            }
        }, work);
    }

    @Override
    public CompletableFuture<Void> sendCapture(String chatId, List<byte[]> pictures, boolean pieces, List<String> to) {
        SendAs as = pieces ? SendAs.PHOTO : SendAs.DOCUMENT;
        List<String> into = writable(to);
        return captureFiles(chatId, pictures).thenAccept(fs -> {
            List<UploadQueue.Upload> uploads = new ArrayList<>();
            for (String id : into) for (Path f : fs) uploads.add(new UploadQueue.Upload(id, f, null, as));
            FileSendings.of(svc).addAll(uploads);
            toasts.tell(window, I18n.n("capture.sending", into.size()));
        }).exceptionally(err -> {
            toasts.tell(window, I18n.t("capture.failed", FileFailures.said(err)));
            return null;
        });
    }

    @Override
    public void onChanged(@Nullable Runnable l) {
        Runnable before = listener;
        if (before != null) jobs.removeListener(before);
        listener = l;
        if (l != null) jobs.addListener(l);
    }

    /** The window went: it hears nothing more. */
    void gone() {
        onChanged(null);
    }
}
