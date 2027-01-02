package app.unichat.claude;

import app.unichat.support.PathParts;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lessons of `.claude/lessons.tsv` hold over the whole repository, and each catches what it was written for. */
class LessonsTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    /** A line each lesson must catch, and the file it would be in. A new lesson comes with one. */
    private static final Map<String, String[]> CAUGHT = Map.ofEntries(
            Map.entry("fake-tool-skipped-on-windows", new String[] {"src/test/java/app/unichat/autosave/XTest.java", "    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS) // the fake tool is a shell script"}), // lesson-ok: fake-tool-skipped-on-windows
            Map.entry("map-read-then-put", new String[] {"src/main/java/app/unichat/service/X.java", "        counts.put(m.id(), counts.getOrDefault(m.id(), 0) + 1);"}),
            Map.entry("row-menu-on-node", new String[] {"src/main/java/app/unichat/ui/timeline/ThreadPane.java", "                messageActions.messageMenu(m).show(cell, Side.BOTTOM, 40, -10);"}), // lesson-ok: row-menu-on-node
            Map.entry("weak-listener-never-removed", new String[] {"src/main/java/app/unichat/ui/X.java", "        Icons.SCALE.addListener(new javafx.beans.WeakInvalidationListener(fit));"}), // lesson-ok: weak-listener-never-removed
            Map.entry("focus-within-wait", new String[] {"src/test/java/app/unichat/ui/chats/XPressUiTest.java", "        FxWait.until(\"the list has the keyboard\", list::isFocusWithin);"}), // lesson-ok: focus-within-wait
            Map.entry("press-test-fire", new String[] {"src/test/java/app/unichat/ui/chats/XPressUiTest.java", "        button.fire();"}), // lesson-ok: press-test-fire
            Map.entry("doubled-apostrophe", new String[] {"src/main/resources/app/unichat/i18n/messages_x.properties", "a.b=It can''t travel"}), // lesson-ok: doubled-apostrophe
            Map.entry("vault-state-of-a-round", new String[] {"src/test/java/app/unichat/cloud/XTest.java", "        assertEquals(CloudSync.VaultState.OPEN, desk.round().vault());"}), // lesson-ok: vault-state-of-a-round
            Map.entry("cut-by-code-point", new String[] {"src/main/java/app/unichat/service/X.java", "        return s.substring(0, s.offsetByCodePoints(0, MAX)) + \"…\";"}), // lesson-ok: cut-by-code-point
            Map.entry("window-names-emoji", new String[] {"src/main/java/app/unichat/ui/emoji/X.java", "        b.setAccessibleText(I18n.t(\"emoji.named\", e));"}), // lesson-ok: window-names-emoji
            Map.entry("window-judges-site", new String[] {"src/main/java/app/unichat/ui/login/X.java", "        return DiscordToken.isToken(t) ? done : null;"}), // lesson-ok: window-judges-site
            Map.entry("signed-on-web-client", new String[] {"src/main/java/app/unichat/cloud/X.java", "        return Http.send(HttpClients.Kind.WEB.client(), b.header(\"Authorization\", auth).build(), h);"}), // lesson-ok: signed-on-web-client
            Map.entry("regex-dotstar-slash", new String[] {"src/main/java/app/unichat/service/X.java", "        String name = url.replaceAll(\".*/\", \"\");"}), // lesson-ok: regex-dotstar-slash
            Map.entry("accent-fold", new String[] {"src/main/java/app/unichat/service/X.java", "        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll(\"\\\\p{M}\", \"\");"}), // lesson-ok: accent-fold
            Map.entry("backoff-by-hand", new String[] {"src/main/java/app/unichat/server/X.java", "        long ms = FIRST_MS << Math.min(failures - 1, 10);"}), // lesson-ok: backoff-by-hand
            Map.entry("loaded-by-walking", new String[] {"src/main/java/app/unichat/service/X.java", "        for (Message m : svc.messages(chatId)) if (m.id().equals(messageId)) return m;"}), // lesson-ok: loaded-by-walking
            Map.entry("sentence-from-pieces", new String[] {"src/main/java/app/unichat/ui/X.java", "        String yes = what.substring(0, 1).toLowerCase(I18n.locale()) + what.substring(1);"}), // lesson-ok: sentence-from-pieces
            Map.entry("shared-http-client-kept", new String[] {"src/main/java/app/unichat/login/X.java", "    private final HttpClient http = HttpClients.Kind.LOCAL.client();"}), // lesson-ok: shared-http-client-kept
            Map.entry("connect-timeout-keeps-body", new String[] {"src/main/java/app/unichat/matrix/X.java", "        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();"}), // lesson-ok: connect-timeout-keeps-body
            Map.entry("chat-setter-counts", new String[] {"src/main/java/app/unichat/model/Chat.java", "    public void setMuted(boolean muted) { this.muted = muted; }"}), // lesson-ok: chat-setter-counts
            Map.entry("key-asked-per-press", new String[] {"src/main/java/app/unichat/ui/X.java", "        KeyAction a = Core.keys().action(name(e), state());"}), // lesson-ok: key-asked-per-press
            Map.entry("jsoup-select-rows", new String[] {"src/main/java/app/unichat/service/X.java", "        for (Element row : e.select(\"tr\")) {"}), // lesson-ok: jsoup-select-rows
            Map.entry("window-drains-queue", new String[] {"src/main/java/app/unichat/UnichatApp.java", "        SendQueue.of(svc).drain();"}), // lesson-ok: window-drains-queue
            Map.entry("extension-by-hand", new String[] {"src/main/java/app/unichat/codec/X.java", "        String out = (dot > 0 ? name.substring(0, dot) : name) + \".mp4\";"}), // lesson-ok: extension-by-hand
            Map.entry("discord-entire", new String[] {"src/main/java/app/unichat/matrix/X.java", "        bots.query(Network.DISCORD, \"guilds bridge \" + id + \" --entire\");"}), // lesson-ok: discord-entire
            Map.entry("message-html-field", new String[] {"src/main/java/app/unichat/ui/timeline/X.java", "        if (m.html() != null) return blocks;"}), // lesson-ok: message-html-field
            Map.entry("ui-server-walk", new String[] {"src/main/java/app/unichat/ui/timeline/X.java", "        Chat server = SpaceTree.serverOf(c, svc.chats());"}), // lesson-ok: ui-server-walk
            Map.entry("whole-sync-tree", new String[] {"src/main/java/app/unichat/matrix/SyncCache.java", "        JsonNode sync = MatrixClient.JSON.readTree(file().toFile());"}), // lesson-ok: whole-sync-tree
            Map.entry("httpclient-close-waits", new String[] {"src/main/java/app/unichat/wire/X.java", "        http.close();"}),
            Map.entry("http-answer-whole", new String[] {"src/main/java/app/unichat/wire/X.java", "        x.getResponseBody().write(body);"}),
            Map.entry("homeserver-env", new String[] {"src/main/java/app/unichat/server/X.java", "        supervisor.start(HOMESERVER, hs, command, hs.resolve(\"tuwunel.log\"));"}),
            Map.entry("plain-http-request", new String[] {"src/main/java/app/unichat/cloud/X.java", "        http.send(HttpRequest.newBuilder(uri).build(), handler);"}),
            Map.entry("process-destroy-closes-output",new String[] {"src/main/java/app/unichat/server/X.java", "        p.destroy();"}),
            Map.entry("copy-then-read-live-size", new String[] {"src/test/java/X.java", "        List.copyOf(server.log).subList(from, server.log.size());"}), // lesson-ok: copy-then-read-live-size
            Map.entry("test-player-paused-once", new String[] {"src/test/java/X.java", "        FxWait.onFx(p::pause);"}), // lesson-ok: test-player-paused-once
            Map.entry("player-tries-waited-at-once", new String[] {"src/test/java/X.java", "        PlayerTries.waitingWith((wait, then) -> Platform.runLater(then));"}), // lesson-ok: player-tries-waited-at-once
            Map.entry("test-sleep", new String[] {"src/test/java/X.java", "        Thread.sleep(200);"}), // lesson-ok: test-sleep
            Map.entry("test-collected-negated", new String[] {"src/test/java/X.java", "        assertFalse(Collected.collected(ref), \"held\");"}), // lesson-ok: test-collected-negated
            Map.entry("key-read-by-window", new String[] {"src/main/java/app/unichat/ui/timeline/X.java", "        if (e.getCode() == KeyCode.ESCAPE) close();"}), // lesson-ok: key-read-by-window
            Map.entry("web-controlled-field", new String[] {"src/main/resources/app/unichat/wire/web/views/x.js", "  return html`<input id=${id} value=${f.initial}/>`;"}), // lesson-ok: web-controlled-field
            Map.entry("test-scheduled-delay", new String[] {"src/test/java/X.java", "        timer.schedule(() -> \"x\", 1, TimeUnit.MILLISECONDS).get();"}), // lesson-ok: test-scheduled-delay
            Map.entry("test-real-browsers", new String[] {"src/test/java/X.java", "        Core.use(BrowserSignIns.ROLE);"}), // lesson-ok: test-real-browsers
            Map.entry("test-timed-wait", new String[] {"src/test/java/X.java", "        assertTrue(done.await(5, TimeUnit.SECONDS));"}), // lesson-ok: test-timed-wait
            Map.entry("test-implicit-exit", new String[] {"src/test/java/X.java", "        Platform.setImplicitExit(true);"}), // lesson-ok: test-implicit-exit
            Map.entry("web-view-returns-false", new String[] {"src/main/resources/app/unichat/wire/web/views/x.js", "  return actions.length > 0 && html`<div class=\"list-actions\">`;"}),
            Map.entry("web-heard-for-page-life", new String[] {"src/main/resources/app/unichat/wire/web/views/x.js", "    hearing ??= newChat_onChanged(listener(() => shown?.refresh()));"}),
            Map.entry("web-failure-cached", new String[] {"src/main/resources/app/unichat/wire/web/views/x.js", "  if (!photos.has(url)) photos.set(url, chat_media_3(url, 88, 88).then(fileAddress).catch(() => null));"}),
            Map.entry("web-every-chat", new String[] {"src/main/resources/app/unichat/wire/web/x.js", "      const chats = await chat_chats();"}),
            Map.entry("web-status-per-line", new String[] {"src/main/resources/app/unichat/wire/web/views/x.js", "  html`<li class=\"task\" role=\"status\">`"}), // lesson-ok: web-status-per-line
            Map.entry("ui-protection-start", new String[] {"src/main/java/app/unichat/ui/X.java", "        Core.protection().start(in, out, level);"}), // lesson-ok: ui-protection-start
            Map.entry("ui-draws-from-the-held-look", new String[] {"src/main/java/app/unichat/ui/chats/X.java", "        boolean compact = Core.preferences().compactList();"}), // lesson-ok: ui-draws-from-the-held-look
            Map.entry("ui-upload-queue", new String[] {"src/main/java/app/unichat/ui/X.java", "        UploadQueue.of(svc).addAll(uploads);"}), // lesson-ok: ui-upload-queue
            Map.entry("ui-service-class", new String[] {"src/main/java/app/unichat/ui/X.java", "        if (svc instanceof MockChatService) return;"}), // lesson-ok: ui-service-class
            Map.entry("ui-trusts-computers", new String[] {"src/main/java/app/unichat/ui/X.java", "        var names = cloud.computers();"}),
            Map.entry("ui-toggle-reaction", new String[] {"src/main/java/app/unichat/ui/X.java", "        var _ = svc.toggleReaction(chatId, m.id(), emoji);"}), // lesson-ok: ui-toggle-reaction
            Map.entry("ui-way-by-id", new String[] {"src/main/java/app/unichat/ui/X.java", "        if (\"protected\".equals(w.id())) onProtect.run();"}), // lesson-ok: ui-way-by-id
            Map.entry("static-text", new String[] {"src/main/java/X.java", "    private static final String TITLE = I18n.t(\"x\");"}),
            Map.entry("powershell-modules", new String[] {"src/main/java/X.java", "        Process p = new ProcessBuilder(\"powershell\", \"-Command\", script).start();"}), // lesson-ok: powershell-modules
            Map.entry("gif-as-image", new String[] {"src/main/java/X.java", "        view.setImage(new Image(file + \".gif\"));"}),
            Map.entry("stop-on-scene-null", new String[] {"src/main/java/app/unichat/ui/X.java", "            if (scene == null) ticks.stop();"}),
            Map.entry("css-accent-loop", new String[] {"src/main/resources/x.css", ".root { -accent: derive(-accent, 20%); }"}),
            Map.entry("css-label-min-width", new String[] {"src/main/resources/x.css", ".unread-badge { -fx-min-width: 20; }"}),
            Map.entry("ffmpeg-input", new String[] {"src/main/java/X.java", "List.of(bin, \"-protocol_whitelist\", \"file\", \"-i\", in)"}),
            Map.entry("oauth-state-equals", new String[] {"src/main/java/app/unichat/cloud/X.java", "        if (!state.equals(q.get(\"state\"))) {"}),
            Map.entry("http-client-per-call", new String[] {"src/main/java/X.java", "        HttpClient http = HttpClient.newBuilder().build();"}),
            Map.entry("test-future-join", new String[] {"src/test/java/X.java", "        svc.send(m).join();"}), // lesson-ok: test-future-join
            Map.entry("test-field-core-call", new String[] {"src/test/java/X.java", "    private final boolean shown = Core.preferences().notificationPreview();"}), // lesson-ok: test-field-core-call
            Map.entry("ai-buttons-by-hand", new String[] {"src/test/java/X.java", "        AiReplyButton.SHOWN.set(true);"}), // lesson-ok: ai-buttons-by-hand
            Map.entry("extend-selection", new String[] {"src/main/java/X.java", "        input.extendSelection(0);"}), // lesson-ok: extend-selection
            Map.entry("own-process", new String[] {"src/main/java/app/unichat/stt/X.java", "        Process p = new ProcessBuilder(cmd).start();"}),
            Map.entry("row-node-across-turns", new String[] {"src/test/java/app/unichat/ui/XUiTest.java",
                    "        Node line = FxWait.fx(() -> thread.lookup(\".range-marker-end\").getParent());"}), // lesson-ok: row-node-across-turns
            Map.entry("redraws-by-hand", new String[] {"src/main/java/app/unichat/ui/X.java",
                    "        Redraws.PENDING.incrementAndGet();"}), // lesson-ok: redraws-by-hand
            Map.entry("fx-coalesce-by-hand", new String[] {"src/main/java/app/unichat/ui/X.java",
                    "        if (scheduled.compareAndSet(false, true)) Platform.runLater(() -> {"}),
            Map.entry("script-spanish", new String[] {"native/x.sh", "  echo \"Descargando $asset $tag...\""}),
            Map.entry("ffmpeg-raw-input", new String[] {"src/main/java/X.java", "        List.of(ffmpeg, \"-i\", picture.toString(), out)"}),
            Map.entry("cut-by-chars", new String[] {"src/main/java/X.java", "        return name.substring(0, NAME_MAX) + \"…\";"}),
            Map.entry("bounded-map", new String[] {"src/main/java/X.java", "        @Override protected boolean removeEldestEntry(Map.Entry<K, V> e) {"}),
            Map.entry("atomic-move",new String[] {"src/main/java/X.java", "        Files.move(tmp, file, REPLACE_EXISTING, ATOMIC_MOVE);"}),
            Map.entry("helper-activates-the-core", new String[] {"native/X.swift", "    guard let url = unichat.bundleURL, url.pathExtension == \"app\" else {"}),
            Map.entry("player-dispose-on-fx", new String[] {"src/main/java/app/unichat/ui/media/X.java", "        if (player != null) player.dispose();"}),
            Map.entry("player-status-heard-off-fx", new String[] {"src/main/java/app/unichat/ui/media/X.java", "        p.statusProperty().addListener((o, a, st) -> draw(st));"}), // lesson-ok: player-status-heard-off-fx
            Map.entry("test-exact-news-count", new String[] {"src/test/java/app/unichat/web/X.java", "        p.waitFor(\"window.heard.bars === \" + (heard + 3));"}), // lesson-ok: test-exact-news-count
            Map.entry("shared-temp-name", new String[] {"src/main/java/app/unichat/api/X.java", "        Path dir = Path.of(System.getProperty(\"java.io.tmpdir\"), \"unichat\");"}), // lesson-ok: shared-temp-name
            Map.entry("soft-picture-cache", new String[] {"src/main/java/app/unichat/ui/media/X.java", "    private static final Map<String, SoftReference<Image>> CACHE = new HashMap<>();"}),
            Map.entry("unbounded-picture-map", new String[] {"src/main/java/app/unichat/ui/emoji/X.java", "    private static final Map<String, java.util.Optional<Image>> MET = new java.util.HashMap<>();"}),
            Map.entry("weak-shared-listener", new String[] {"src/main/java/app/unichat/service/X.java", "    private final BiConsumer<String, Place> onPlace = this::placed;"}));

    @Test
    void theRepositoryKeepsEveryLesson() throws IOException {
        var lessons = new Lessons(ROOT);
        var found = new ArrayList<Lessons.Finding>();
        // The scripts at the root (install-mac.sh, package.sh, package.ps1…), without the folders below it, which
        // are walked only where they are ours (target/ and .git/ are not).
        try (Stream<Path> top = Files.list(ROOT)) {
            for (Path f : top.filter(Files::isRegularFile).toList()) found.addAll(lessons.check(f));
        }
        for (String dir : new String[] {"src", "native", "packaging", "server", "tools", ".github"}) {
            if (!Files.isDirectory(ROOT.resolve(dir))) continue;
            try (Stream<Path> files = Files.walk(ROOT.resolve(dir))) {
                for (Path f : files.filter(Files::isRegularFile).toList()) found.addAll(lessons.check(f));
            }
        }
        assertTrue(found.isEmpty(), "Lessons broken (.claude/lessons.tsv):\n" + String.join("\n",
                found.stream().map(Object::toString).toList()));
    }

    @Test
    void eachLessonCatchesItsExampleAndALineMayExplainItself(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve(".claude"));
        Files.copy(ROOT.resolve(".claude/lessons.tsv"), root.resolve(".claude/lessons.tsv"));
        var lessons = new Lessons(root);
        for (Lessons.Lesson l : lessons.all()) {
            String[] example = CAUGHT.get(l.id());
            assertNotNull(example, "Lesson " + l.id() + " needs an example in LessonsTest.CAUGHT");
            Path file = root.resolve(example[0]);
            Files.createDirectories(PathParts.parent(file));
            Files.writeString(file, "first line\n" + example[1] + "\n");
            var found = lessons.check(file);
            assertEquals(1, found.size(), l.id() + " should catch: " + example[1]);
            assertEquals(2, found.get(0).line());
            Files.writeString(file, example[1] + " // lesson-ok: " + l.id() + "\n");
            assertTrue(lessons.check(file).isEmpty(), l.id() + ": lesson-ok should exempt the line");
        }
    }

    /** map-read-then-put sees the same map and key read and put back whatever the key's shape, a call's too. */
    @Test
    void aMapReadAndPutBackIsCaughtWithAnyKey(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve(".claude"));
        Files.copy(ROOT.resolve(".claude/lessons.tsv"), root.resolve(".claude/lessons.tsv"));
        Path file = root.resolve("src/main/java/app/unichat/service/X.java");
        Files.createDirectories(PathParts.parent(file));
        Files.writeString(file, """
                        counts.put(chatId, counts.getOrDefault(chatId, 0) + 1);
                        counts.put(m.id(), counts.getOrDefault(m.id(), 0) + 1);
                        seen.put(m.id(), seen.get(m.id()) + 1);
                        counts.put(a, other.getOrDefault(a, 0) + 1);
                        counts.put(m.id(), counts.getOrDefault(m.idOf(), 0));
                """);
        var found = new Lessons(root).check(file).stream().filter(f -> f.lesson().id().equals("map-read-then-put"))
                .map(Lessons.Finding::line).toList();
        assertEquals(List.of(1, 2, 3), found, "the same map and key, a plain name or a call; never another map or key");
    }

    @Test
    void globsMatchFromTheRoot() {
        assertTrue(Lessons.glob("src/test/**/*.java").matcher("src/test/java/app/unichat/A.java").matches());
        assertTrue(Lessons.glob("src/**/*.java").matcher("src/A.java").matches());
        assertFalse(Lessons.glob("src/test/**/*.java").matcher("src/main/java/A.java").matches());
        assertTrue(Lessons.glob("ui/*.{css,java}").matcher("ui/a.css").matches());
        assertFalse(Lessons.glob("ui/*.java").matcher("ui/sub/a.java").matches());
    }

    @Test
    void readsTheHooksJson() {
        String json = "{\"tool_input\":{\"file_path\":\"C:\\\\repo\\\\A.java\",\"command\":\"echo \\\"hi\\\" \\u00e9\"}}";
        assertEquals("C:\\repo\\A.java", HookInput.string(json, "file_path"));
        assertEquals("echo \"hi\" é", HookInput.string(json, "command"));
        assertNull(HookInput.string(json, "missing"));
    }
}
