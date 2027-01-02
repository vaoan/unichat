package app.unichat.service.picks;

import app.unichat.api.Core;
import app.unichat.api.GifSearching;
import app.unichat.api.Picks;
import app.unichat.model.Gif;
import app.unichat.api.GifProviderInfo;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.RoomFeatures;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a window offers to pick, as the core decides it: refusals, the GIF search's pace, the suggestions. */
class PicksTest {
    /** The demo, telling the stickers and GIFs sent. */
    static final class Recorded extends ScriptedChatService {
        final List<String> sent = new CopyOnWriteArrayList<>();
        volatile java.util.Set<String> saved = java.util.Set.of();

        @Override public void keepSaved(java.util.Collection<String> urls) { saved = java.util.Set.copyOf(urls); }

        final List<MediaLibrary.Item> stickers = new CopyOnWriteArrayList<>();

        @Override public CompletableFuture<Void> sendSticker(String chatId, MediaLibrary.Item item, @Nullable String replyToId) {
            stickers.add(item);
            sent.add("sticker:" + item.url() + (replyToId == null ? "" : "↩" + replyToId));
            return CompletableFuture.completedFuture(null);
        }

        @Override public CompletableFuture<Void> sendGif(String chatId, Path file, String mime, int width, int height, @Nullable String replyToId) {
            sent.add("gif:" + file.getFileName());
            return CompletableFuture.completedFuture(null);
        }

        @Override public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
            return CompletableFuture.completedFuture(Path.of("saved.mp4"));
        }
    }

    /** A provider that counts its searches. */
    static final class Provider implements GifSearching {
        final AtomicInteger asked = new AtomicInteger();

        @Override public List<GifProviderInfo> providers() { return List.of(); }
        @Override public int active() { return 1; }
        @Override public List<Gif> search(String query, int limit) {
            asked.incrementAndGet();
            return List.of(new Gif("p", query, query, "https://p/" + query + ".gif", null, "https://p/" + query + ".gif", 10, 10));
        }
        @Override public List<Gif> trending(int limit) { return search("", limit); }
        final List<String> downloaded = new CopyOnWriteArrayList<>();
        /** Run while a file is fetched (the person goes on searching meanwhile). */
        volatile @Nullable Runnable onDownload;
        @Override public Path download(String url, String ext) {
            Runnable r = onDownload;
            if (r != null) r.run();
            downloaded.add(url);
            return Path.of("dl" + ext);
        }
    }

    @TempDir Path dir;
    private final Recorded svc = new Recorded();
    private final ManualLater later = new ManualLater();
    private final Instant[] now = {Instant.parse("2026-12-26T10:00:00Z")};
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now[0]; }
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), later, clock, Runnable::run);
    private final Picks picks = views.composing().picks("w");
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private final Provider provider = new Provider();
    private final MediaLibrary.Item sticker = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/a", "image/png", 8, 8, null);
    private String chat;

    @BeforeEach
    void setUp() {
        views.composing().picking().useLibrary(new MediaLibrary(dir.resolve("lib.json")));
        views.bars("w").onToast(t -> toasts.add(t.text()));
        chat = svc.chats().get(0).id();
        Core.use(provider);
    }

    @AfterEach
    void stop() {
        Core.use(GifSearching.NONE);
        WindowViews.forget(svc);
        svc.stop();
    }

    private void refuseAll() throws com.fasterxml.jackson.core.JsonProcessingException {
        app.unichat.Present.of(svc.chat(chat)).setFeatures(RoomFeatures.parse(new ObjectMapper().readTree("{\"edit\":2}")));
    }

    @Test
    void aChatThatRefusesStickersSaysSoAndSendsNothing() throws Exception {
        refuseAll();
        assertFalse(picks.takes(chat, MediaLibrary.Kind.STICKER));
        picks.sendSticker(chat, sticker).get();
        assertTrue(svc.sent.isEmpty());
        assertEquals(List.of(I18n.t("library.stickerNotAccepted")), toasts);
    }

    @Test
    void aGifTheChatRefusesIsSaidAndNotSent() throws Exception {
        refuseAll();
        picks.sendGif(chat, new MediaLibrary.Item(MediaLibrary.Kind.GIF, "mxc://g/a", "video/mp4", 8, 8, null)).get();
        assertTrue(svc.sent.isEmpty());
        assertEquals(List.of(I18n.t("library.gifNotAccepted")), toasts);
    }

    @Test
    void aStickerAnswersTheReplyAndGoesAmongTheRecents() throws Exception {
        Message theirs = svc.messages(chat).stream().filter(m -> !m.outgoing()).findFirst().orElseThrow();
        views.composing().box("w").reply(chat, theirs.id());
        picks.sendSticker(chat, sticker).get();
        assertEquals(List.of("sticker:mxc://s/a↩" + theirs.id()), svc.sent);
        assertEquals(List.of(sticker), picks.recents(MediaLibrary.Kind.STICKER));
        picks.sendSticker(chat, sticker).get();
        assertEquals("sticker:mxc://s/a", svc.sent.getLast(), "the reply was the first's");
    }

    @Test
    void theGifSearchWaitsForThePauseAndItsResultsStandTenMinutes() {
        picks.searchGifs("g");
        picks.searchGifs("ga");
        later.runDue(449);
        assertEquals(0, provider.asked.get(), "still typing");
        later.runDue(450);
        assertEquals(1, provider.asked.get(), "only the last change is searched");
        assertEquals(List.of("ga"), picks.gifs().found().stream().map(Gif::id).toList());
        assertEquals(I18n.t("gif.results"), picks.gifs().title());
        assertTrue(picks.gifs().providers(), "one is on: the results' section");
        picks.searchGifs("ga");
        later.runAll();
        assertEquals(1, provider.asked.get(), "the same search again is what's shown");
        now[0] = now[0].plusSeconds(600);
        picks.searchGifs("ga");
        later.runAll();
        assertEquals(2, provider.asked.get(), "ten minutes later it's asked again");
    }

    @Test
    void withNoProviderTheTabSaysHowToTurnOneOn() {
        Core.use(GifSearching.NONE);
        picks.searchGifs("");
        later.runAll();
        assertEquals(I18n.t("gif.needProvider"), picks.gifs().notice());
        assertFalse(picks.gifs().providers(), "the tab is the notice alone");
    }

    @Test
    void oneEmojiAloneSuggestsItsStickersButNotWhileEditing() throws Exception {
        com.fasterxml.jackson.databind.JsonNode info = new ObjectMapper().readTree("{\"fi.mau.bridged_sticker\":{\"emoji\":\"😂\"}}");
        for (int i = 0; i < Picks.MOST_SUGGESTED + 3; i++) {
            picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/" + i, "image/png", 8, 8, info));
        }
        Picks.Suggested s = picks.suggestions(chat, "😂");
        assertEquals(Picks.MOST_SUGGESTED, s.stickers().size(), "a row's worth");
        assertEquals(I18n.t("sticker.suggestions", "😂"), s.a11y());
        assertTrue(picks.suggestions(chat, "😂 hola").stickers().isEmpty(), "not with a word");
        svc.sendText(chat, "mío", null).get();
        Message mine = svc.messages(chat).getLast();
        svc.rewrite(chat, mine.id(), x -> x.setStatus(app.unichat.model.MessageStatus.SENT)); // on the server: editable
        assertEquals("mío", views.composing().box("w").edit(chat, mine.id()));
        assertTrue(picks.suggestions(chat, "😂").stickers().isEmpty(), "an edit sends text");
    }

    @Test
    void theEmojiAreFoundByTheirNames() {
        assertTrue(picks.findEmoji("corazon rojo").contains("❤️") || picks.findEmoji("red heart").contains("❤️"));
        assertEquals(EmojiList.all().size(), picks.groups().stream().mapToInt(g -> g.emoji().size()).sum());
        assertEquals(EmojiList.QUICK, picks.quickReactions(6), "the usual six until there's history");
    }

    @Test
    void aFavouriteIsKeptOnDiskByTheCoreWhicheverWindowSavedIt() {
        picks.toggleFavorite(sticker);
        assertTrue(svc.saved.contains(sticker.url()), "kept whatever the cache's limit: " + svc.saved);
        picks.toggleFavorite(sticker);
        assertFalse(svc.saved.contains(sticker.url()), "no longer once it isn't a favourite");
    }

    /**
     * Whether stickers are suggested is the core's answer ({@link Picks#suggestions}): turned off or on, every window is
     * told, so the row showing goes or comes, each time; another preference tells nothing.
     */
    @Test
    void turningSuggestionsOffOrOnTellsEveryWindowAndNothingElseDoes() {
        app.unichat.api.Preferences p = Core.preferences();
        boolean was = p.suggestStickers();
        boolean preview = p.notificationPreview();
        List<String> heard = new CopyOnWriteArrayList<>();
        picks.onChanged(() -> heard.add("w"));
        try {
            p.setNotificationPreview(!preview);
            assertEquals(List.of(), heard, "another preference: nothing");
            p.setSuggestStickers(!was);
            assertEquals(List.of("w"), heard, "turned " + (was ? "off" : "on") + ": told");
            p.setSuggestStickers(!was);
            assertEquals(List.of("w"), heard, "written again as it is: nothing");
            p.setSuggestStickers(was);
            assertEquals(List.of("w", "w"), heard, "and back: told again, not only the first time");
        } finally {
            p.setSuggestStickers(was);
            p.setNotificationPreview(preview);
        }
    }

    @Test
    void aWindowLetGoForRoomHearsNothingMore() {
        List<String> heard = new CopyOnWriteArrayList<>();
        picks.onChanged(() -> heard.add("w"));
        picks.toggleFavorite(sticker);
        assertFalse(heard.isEmpty(), "it hears the library change");
        heard.clear();
        for (int i = 0; i < Picking.KEPT; i++) views.composing().picks("other-" + i); // as many windows as are kept
        picks.toggleFavorite(sticker);
        assertTrue(heard.isEmpty(), "let go for room: its listener went with it");
    }

    @Test
    void aReactionThatIsntAnEmojiIsNotKept() {
        picks.reacted("$(rm -rf ~)");
        picks.reacted("x".repeat(10_000));
        picks.reacted("🔥");
        picks.reacted("👍🏽"); // with a skin tone: still one emoji
        assertEquals(java.util.Set.of("🔥", "👍🏽"), java.util.Set.copyOf(picks.reactedMost(10)));
    }

    @Test
    void onlyWhatsOnTheServerOrAtAProviderIsKeptAndNoMoreThanTheMost() throws Exception {
        assertFalse(picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "file:///etc/passwd", "image/png", 8, 8, null)));
        assertFalse(picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "https://x/s.png", "image/png", 8, 8, null)),
                "a sticker is the server's");
        com.fasterxml.jackson.databind.JsonNode big = new ObjectMapper().readTree("{\"x\":\"" + "a".repeat(WindowPicks.MOST_INFO) + "\"}");
        assertFalse(picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/big", "image/png", 8, 8, big)));
        picks.used(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "file:///x", "image/png", 8, 8, null));
        assertTrue(picks.favorites(MediaLibrary.Kind.STICKER).isEmpty());
        assertTrue(picks.recents(MediaLibrary.Kind.STICKER).isEmpty());
        assertFalse(picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.GIF, "https://p/g.gif", "image/gif", 8, 8, null)),
                "a provider's GIF the core never gave");
        assertEquals(I18n.t("library.notKept", I18n.t("library.kind.gif")), toasts.getLast(), "said");
        picks.searchGifs("g");
        later.runAll();
        assertTrue(picks.toggleFavorite(picks.gifs().found().getFirst().item()), "one the core found is kept");
        assertEquals(I18n.t("library.added", I18n.t("library.kind.gif")), toasts.getLast(), "the core says how it went");
        toasts.clear();
        for (int i = 0; i < WindowPicks.MOST_FAVORITES; i++) {
            picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/" + i, "image/png", 8, 8, null));
        }
        toasts.clear();
        assertFalse(picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/more", "image/png", 8, 8, null)));
        assertEquals(WindowPicks.MOST_FAVORITES, picks.favorites(MediaLibrary.Kind.STICKER).size());
        assertEquals(List.of(I18n.t("library.favoritesFull", WindowPicks.MOST_FAVORITES)), toasts, "only that: nothing was removed");
        assertFalse(picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/0", "image/png", 8, 8, null)),
                "taking one away still goes");
    }

    @Test
    void aGifTheCoreNeverGaveIsNeverFetched() throws Exception {
        picks.sendGif(chat, new MediaLibrary.Item(MediaLibrary.Kind.GIF, "https://169.254.169.254/latest/meta-data", "image/gif", 8, 8, null)).get();
        assertTrue(provider.downloaded.isEmpty(), provider.downloaded.toString());
        assertEquals(List.of(I18n.t("gif.sendFailed")), toasts);
        picks.searchGifs("ga");
        later.runAll();
        Gif found = picks.gifs().found().getFirst();
        picks.sendGif(chat, found.item()).get();
        assertEquals(List.of(found.item().url()), provider.downloaded, "one it found goes");
    }

    @Test
    void aGifAWindowKeptOrDressedAsAKeptOneIsNeverFetched() throws Exception {
        MediaLibrary.Item planted = new MediaLibrary.Item(MediaLibrary.Kind.GIF, "https://169.254.169.254/latest/meta-data", "image/gif", 8, 8, null);
        picks.toggleFavorite(planted);
        picks.used(planted);
        picks.seen(planted);
        assertTrue(picks.favorites(MediaLibrary.Kind.GIF).isEmpty() && picks.recents(MediaLibrary.Kind.GIF).isEmpty(), "never kept");
        picks.searchGifs("ga");
        later.runAll();
        MediaLibrary.Item real = picks.gifs().found().getFirst().item();
        picks.toggleFavorite(real);
        picks.searchGifs("otro");
        later.runAll(); // the found list moves on: the favourite is what's left of it
        MediaLibrary.Item dressed = new MediaLibrary.Item(MediaLibrary.Kind.GIF, planted.url(), real.mime(), real.width(), real.height(), real.info());
        picks.sendGif(chat, dressed).get();
        picks.sendGif(chat, planted).get();
        assertTrue(provider.downloaded.isEmpty(), "the same sizes aren't the same address: " + provider.downloaded);
        picks.sendGif(chat, new MediaLibrary.Item(MediaLibrary.Kind.GIF, real.url(), "video/mp4", 1, 1, null)).get();
        assertEquals(List.of(real.url()), provider.downloaded);
        assertEquals(".gif", svc.sent.getLast().substring(svc.sent.getLast().lastIndexOf('.')), "the core's own item, not the window's copy");
    }

    @Test
    void aGifSentGoesToRecentsAsTheCoreFoundItEvenOnceTheSearchMovedOn() throws Exception {
        picks.searchGifs("ga");
        later.runAll();
        MediaLibrary.Item real = picks.gifs().found().getFirst().item();
        provider.onDownload = () -> { // the person types another search while it uploads
            picks.searchGifs("otro");
            later.runAll();
        };
        picks.sendGif(chat, new MediaLibrary.Item(MediaLibrary.Kind.GIF, real.url(), "text/html", 99_999, 99_999, null)).get();
        assertEquals(List.of(real), picks.recents(MediaLibrary.Kind.GIF), "sent, so recent: the core's own item");
        var _ = picks.act(real, Picks.Act.REMOVE_RECENT);
        picks.searchGifs("ga");
        later.runAll();
        assertTrue(picks.toggleFavorite(new MediaLibrary.Item(MediaLibrary.Kind.GIF, real.url(), "text/html", 99_999, 99_999, null)));
        assertEquals(List.of(real), picks.favorites(MediaLibrary.Kind.GIF), "kept as found, never with the window's mime or sizes");
    }

    @Test
    void takingAFavouriteAwayIsSaidByTheCore() {
        picks.toggleFavorite(sticker);
        assertFalse(picks.toggleFavorite(sticker));
        String what = I18n.t("library.kind.sticker");
        assertEquals(List.of(I18n.t("library.added", what), I18n.t("library.removed", what)), toasts);
    }

    @Test
    void emojiAreKeptAsRecentsAndFavourites() {
        picks.used(MediaLibrary.emoji("🔥"));
        assertEquals(List.of("🔥"), picks.recents(MediaLibrary.Kind.EMOJI).stream().map(MediaLibrary.Item::url).toList());
        assertTrue(picks.toggleFavorite(MediaLibrary.emoji("👍🏽")));
        assertFalse(picks.toggleFavorite(MediaLibrary.emoji("not one")));
        assertEquals(List.of("👍🏽"), picks.favorites(MediaLibrary.Kind.EMOJI).stream().map(MediaLibrary.Item::url).toList());
    }

    @Test
    void aStickerGoesOnlyFromTheServerAndNeverWithAStrangersMark() throws Exception {
        picks.sendSticker(chat, new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "https://x/s.png", "image/png", 8, 8, null)).get();
        com.fasterxml.jackson.databind.JsonNode big = new ObjectMapper().readTree("{\"x\":\"" + "a".repeat(WindowPicks.MOST_INFO) + "\"}");
        picks.sendSticker(chat, new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/big", "image/png", 8, 8, big)).get();
        assertTrue(svc.sent.isEmpty(), svc.sent.toString());
        assertEquals(List.of(I18n.t("sticker.sendFailed"), I18n.t("sticker.sendFailed")), toasts);
        com.fasterxml.jackson.databind.JsonNode marked = new ObjectMapper().readTree(
                "{\"size\":3,\"" + MediaLibrary.ORIGINAL + "\":{\"kind\":\"STICKER\",\"url\":\"mxc://their/choice\"}}");
        MediaLibrary.Item theirs = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/t", "image/png", 8, 8, marked);
        picks.seen(theirs);
        assertFalse(app.unichat.Present.of(picks.recents(MediaLibrary.Kind.STICKER).getFirst().info()).has(MediaLibrary.ORIGINAL), "kept without it");
        picks.sendSticker(chat, theirs).get();
        com.fasterxml.jackson.databind.JsonNode went = app.unichat.Present.of(svc.stickers.getFirst().info());
        assertFalse(went.has(MediaLibrary.ORIGINAL), "it would name what my echo is taken for");
        assertEquals(3, went.path("size").asInt(), "the rest goes");
    }

    private static List<String> ids(List<Picks.EmojiSection> sections) {
        return sections.stream().map(Picks.EmojiSection::id).toList();
    }

    private static List<String> glyphs(Picks.EmojiSection s) {
        return s.emoji().stream().map(Picks.Emoji::glyph).toList();
    }

    @Test
    void eachEmojiListStartsWithWhatTheCoreDecidesAndSaysEachEmojisName() {
        List<Picks.EmojiSection> panel = picks.emojiSections(Picks.EmojiMode.PANEL, "", true);
        assertEquals("favorites", panel.get(0).id());
        assertEquals(I18n.t("emoji.favoritesHint"), panel.get(0).hint(), "with none yet, a hint");
        assertEquals("recents", panel.get(1).id());
        assertNull(panel.get(1).hint(), "no recents: not shown");
        int groups = picks.groups().size();
        assertEquals(2 + groups, panel.size(), "then every group");
        assertEquals(List.of("frequent"), ids(picks.emojiSections(Picks.EmojiMode.REACTIONS, "", true)).subList(0, 1));
        assertEquals(groups, picks.emojiSections(Picks.EmojiMode.PLAIN, "", true).size(), "only the groups");
        String name = app.unichat.Present.of(EmojiSearch.forLanguage(I18n.locale().getLanguage()).name("❤️"));
        List<Picks.EmojiSection> found = picks.emojiSections(Picks.EmojiMode.PANEL, name, true);
        assertEquals(List.of("results"), ids(found), "a search shows only what it found");
        assertEquals(I18n.t("emoji.noResults"), found.getFirst().hint());
        assertTrue(glyphs(found.getFirst()).contains("❤️"));
        Picks.Emoji heart = found.getFirst().emoji().stream().filter(e -> e.glyph().equals("❤️")).findFirst().orElseThrow();
        assertEquals(I18n.t("emoji.named", name), heart.a11y(), "its name, not its glyph");
        assertEquals(heart, picks.emoji("❤️"));
    }

    @Test
    void thePanelsRecentsCatchUpOnlyWhenItsShownAndAreAsManyAsTheCoreSays() {
        List<String> all = EmojiList.all();
        for (int i = 0; i < EmojiSections.RECENTS + 5; i++) picks.used(MediaLibrary.emoji(all.get(i)));
        assertTrue(glyphs(picks.emojiSections(Picks.EmojiMode.PANEL, "", false).get(1)).isEmpty(), "not shown again yet: nothing moves");
        List<String> shown = glyphs(picks.emojiSections(Picks.EmojiMode.PANEL, "", true).get(1));
        assertEquals(EmojiSections.RECENTS, shown.size());
        assertEquals(all.get(EmojiSections.RECENTS + 4), shown.getFirst(), "newest first");
        picks.used(MediaLibrary.emoji(all.get(100)));
        assertEquals(shown, glyphs(picks.emojiSections(Picks.EmojiMode.PANEL, "", false).get(1)));
        for (int i = 0; i < EmojiSections.FREQUENT + 3; i++) picks.reacted(all.get(i));
        assertEquals(EmojiSections.FREQUENT, picks.emojiSections(Picks.EmojiMode.REACTIONS, "", false).getFirst().emoji().size());
    }

    private static List<Picks.Act> acts(List<Picks.ItemChoice> menu) {
        return menu.stream().map(Picks.ItemChoice::act).toList();
    }

    @Test
    void anItemsMenuIsTheCoresAndItsOwnActsAreDoneThere() throws Exception {
        MediaLibrary.Item fire = MediaLibrary.emoji("🔥");
        List<Picks.ItemChoice> menu = picks.menu(fire, null);
        assertEquals(List.of(Picks.Act.USE, Picks.Act.FAVORITE), acts(menu), "an emoji isn't seen big, and isn't a recent yet");
        assertEquals(I18n.t("library.insert"), menu.get(0).label());
        assertEquals(I18n.t("message.addFavorite"), menu.get(1).label());
        picks.used(fire);
        menu = picks.menu(fire, chat);
        assertEquals(List.of(Picks.Act.USE, Picks.Act.FAVORITE, Picks.Act.REMOVE_RECENT), acts(menu));
        assertTrue(menu.get(2).separatorBefore());
        picks.act(fire, Picks.Act.FAVORITE).get();
        assertEquals(I18n.t("message.removeFavorite"), picks.menu(fire, chat).get(1).label());
        picks.act(fire, Picks.Act.REMOVE_RECENT).get();
        assertTrue(picks.recents(MediaLibrary.Kind.EMOJI).isEmpty());
        assertTrue(picks.act(fire, Picks.Act.REMOVE_RECENT).isCompletedExceptionally(), "no longer offered: refused");
        assertTrue(picks.act(fire, Picks.Act.USE).isCompletedExceptionally(), "a window's own");

        com.fasterxml.jackson.databind.JsonNode info = new ObjectMapper().readTree(
                "{\"fi.mau.bridged_sticker\":{\"pack_url\":\"https://t.me/addstickers/cats\"}}");
        MediaLibrary.Item cat = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/cat", "video/webm", 8, 8, info);
        menu = picks.menu(cat, chat);
        assertEquals(List.of(Picks.Act.USE, Picks.Act.ENLARGE, Picks.Act.SHOW_SET, Picks.Act.FAVORITE), acts(menu));
        assertEquals(I18n.t("library.send"), menu.get(0).label());
        assertEquals("https://t.me/addstickers/cats", menu.get(2).value());
        refuseAll();
        assertEquals(List.of(Picks.Act.ENLARGE, Picks.Act.SHOW_SET, Picks.Act.FAVORITE), acts(picks.menu(cat, chat)), "the chat takes no sticker");
    }

    @Test
    void howAnItemIsSeenBigIsTheCores() {
        assertEquals(Picks.Viewer.VIDEO, picks.viewer(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/w", "video/webm", 8, 8, null)));
        assertEquals(Picks.Viewer.VIDEO, picks.viewer(new MediaLibrary.Item(MediaLibrary.Kind.GIF, "mxc://s/g", "video/mp4", 8, 8, null)));
        assertEquals(Picks.Viewer.PICTURE, picks.viewer(sticker));
        assertEquals(Picks.Viewer.PICTURE, picks.viewer(new MediaLibrary.Item(MediaLibrary.Kind.GIF, "mxc://s/n", null, 8, 8, null)));
    }

    private static List<String> ids(Picks.MediaTab tab) {
        return tab.sections().stream().map(Picks.TileSection::id).toList();
    }

    @Test
    void theStickersTabStartsWithFavouritesThenRecentsEachSaidByTheCore() {
        MediaLibrary.Item recent = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/r", "image/png", 8, 8, null);
        picks.used(recent);
        picks.toggleFavorite(sticker);
        Picks.MediaTab tab = picks.stickerTab(chat, "");
        assertTrue(tab.accepted());
        assertEquals(List.of("favorites", "recents"), ids(tab));
        Picks.TileSection favorites = tab.sections().get(0);
        assertEquals(I18n.t("library.favorites"), favorites.title());
        assertTrue(favorites.rebuild(), "the favourites offer to be rebuilt");
        assertFalse(tab.sections().get(1).rebuild());
        assertEquals(sticker, favorites.tiles().get(0).item());
        assertEquals(I18n.t("library.tileSend", I18n.t("library.stickerFavorite")), favorites.tiles().get(0).a11y());
        assertEquals(I18n.t("library.tileSend", I18n.t("library.stickerRecent")), tab.sections().get(1).tiles().get(0).a11y());
        assertEquals(List.of(), tab.notices());
    }

    @Test
    void aChatThatRefusesStickersHasItsTabSaySoAndEachTileToo() throws Exception {
        picks.toggleFavorite(sticker);
        refuseAll();
        Picks.MediaTab tab = picks.stickerTab(chat, "");
        assertFalse(tab.accepted());
        assertEquals(List.of(I18n.t("sticker.networkRefuses")), tab.notices());
        assertEquals(I18n.t("library.stickerTileRefused", I18n.t("library.stickerFavorite")), tab.sections().get(0).tiles().get(0).a11y());
        MediaTabs tabs = new MediaTabs(picks, url -> false, url -> true);
        assertEquals(I18n.t("library.stickerTileRefused", "x"), tabs.tileText(chat, MediaLibrary.Kind.STICKER, "x"));
        assertEquals(I18n.t("library.gifTileRefused", "x"), tabs.tileText(chat, MediaLibrary.Kind.GIF, "x"));
        assertEquals(I18n.t("library.tileSend", "x"), tabs.tileText(null, MediaLibrary.Kind.GIF, "x"), "no chat open: any");
    }

    @Test
    void anEmptyStickersTabSaysThereAreNoneUnlessItHasSets() {
        assertFalse(picks.sets().isEmpty(), "the demo has a set");
        Picks.MediaTab withSets = picks.stickerTab(chat, "");
        assertEquals(List.of(), withSets.sections());
        assertEquals(List.of(), withSets.notices(), "the sets follow");
        Picks noSets = (Picks) java.lang.reflect.Proxy.newProxyInstance(Picks.class.getClassLoader(), new Class<?>[]{Picks.class}, // NOPMD: UseProperClassLoader, made where its interface was loaded
                (p, m, args) -> m.getName().equals("sets") ? List.of() : m.invoke(picks, args));
        assertEquals(List.of(I18n.t("sticker.none")), new MediaTabs(noSets, url -> false, url -> true).stickers(chat, "").notices());
    }

    @Test
    void aStickerSearchIsItsFoundSectionWithItsNotice() {
        Picks.MediaTab tab = picks.stickerTab(chat, "nothing-at-all");
        assertEquals(List.of(), tab.sections());
        assertEquals(List.of(I18n.t("sticker.searchNone", "nothing-at-all")), tab.notices());
    }

    @Test
    void theGifsTabHasTheLibraryOnlyWithNoSearchThenTheResults() {
        MediaLibrary.Item gif = new MediaLibrary.Item(MediaLibrary.Kind.GIF, "mxc://s/g", "image/gif", 8, 8, null);
        picks.toggleFavorite(gif);
        picks.searchGifs("");
        later.runAll();
        Picks.MediaTab tab = picks.gifTab(chat, "");
        assertEquals(List.of("favorites", "results"), ids(tab));
        assertEquals(I18n.t("library.tileSend", I18n.t("library.gifFavorite")), tab.sections().get(0).tiles().get(0).a11y());
        Picks.TileSection results = tab.sections().get(1);
        assertEquals(I18n.t("gif.trending"), results.title());
        assertEquals(I18n.t("library.tileSend", "GIF"), results.tiles().get(0).a11y(), "a GIF without a title is said as one");
        assertEquals(List.of("results"), ids(picks.gifTab(chat, "cat")), "a search shows only what it found");
    }

    @Test
    void theGifsTabWithNoProviderIsOnlyHowToTurnOneOn() {
        Core.use(GifSearching.NONE);
        Picks.MediaTab tab = picks.gifTab(chat, "");
        assertEquals(List.of(new Picks.TileSection("results", "", I18n.t("gif.needProvider"), List.of(), false)), tab.sections());
    }

    @Test
    void theFavouritesTabHasEachKindsSectionOrSaysThereAreNone() {
        assertEquals(List.of(I18n.t("favorites.none")), picks.favoritesTab(chat).notices());
        picks.toggleFavorite(MediaLibrary.emoji("😀"));
        picks.toggleFavorite(sticker);
        Picks.MediaTab tab = picks.favoritesTab(chat);
        assertEquals(List.of("emoji", "stickers"), ids(tab));
        assertEquals(picks.emoji("😀").a11y(), tab.sections().get(0).tiles().get(0).a11y());
        assertEquals(List.of(), tab.notices());
    }

    /** A favourite sticker's tile says the core keeps a very small preview of it, wherever it's drawn; no other tile does. */
    @Test
    void aFavouriteStickersTileHasThePreviewTheCoreKeeps() {
        picks.toggleFavorite(MediaLibrary.emoji("😀"));
        picks.toggleFavorite(sticker);
        Picks.MediaTab favourites = picks.favoritesTab(chat);
        assertEquals(sticker.url(), favourites.sections().get(1).tiles().get(0).preview(), "the favourites tab's sticker");
        assertNull(favourites.sections().get(0).tiles().get(0).preview(), "an emoji has no copy");
        Picks.MediaTab stickers = picks.stickerTab(chat, "");
        assertEquals("favorites", stickers.sections().get(0).id());
        assertEquals(sticker.url(), stickers.sections().get(0).tiles().get(0).preview(), "the stickers tab's favourites");
        MediaLibrary.Item gif = new MediaLibrary.Item(MediaLibrary.Kind.GIF, "mxc://s/gif", "image/gif", 8, 8, null);
        picks.toggleFavorite(gif);
        assertEquals(gif.url(), picks.gifTab(chat, "").sections().get(0).tiles().get(0).preview(), "the GIF tab's favourites");
        assertEquals(gif.url(), picks.favoritesTab(chat).sections().get(2).tiles().get(0).preview(), "the favourites tab's GIFs");
        MediaLibrary.Item other = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/other", "image/png", 8, 8, null);
        assertNull(new MediaTabs(picks, url -> false, url -> true).said(chat, List.of(new Picks.Sticker(other, "x"))).get(0).preview(),
                "a sticker found or in a set that isn't a favourite");
        assertEquals(sticker.url(), new MediaTabs(picks, url -> false, url -> true).said(chat, List.of(new Picks.Sticker(sticker, "x")))
                .get(0).preview(), "a favourite found or in a set");
    }

    /**
     * A favourite saved on another computer has no preview while its copy is still to come; once the copies of a round
     * came it's another tile (a window that drew it failing draws it again), and every window is told once for them all.
     */
    @Test
    void aFavouriteWhoseCopyCameIsAnotherTileAndEachWindowIsToldOnce() {
        svc.missing = java.util.Set.of(sticker.url());
        picks.toggleFavorite(sticker);
        Picks.Tile before = picks.favoritesTab(chat).sections().get(0).tiles().get(0);
        assertNull(before.preview(), "no copy yet: no preview");
        AtomicInteger told = new AtomicInteger();
        picks.onChanged(told::incrementAndGet);
        try {
            svc.missing = java.util.Set.of();
            assertEquals(0, told.get(), "nothing told before the copies came");
            svc.copiesArrived(java.util.Set.of("a.webp", "b.webm"));
            assertEquals(1, told.get(), "once for the round's copies");
            Picks.Tile after = picks.favoritesTab(chat).sections().get(0).tiles().get(0);
            assertEquals(sticker.url(), after.preview());
            assertNotEquals(before, after, "another tile: drawn again");
        } finally {
            picks.onChanged(null);
        }
    }

    /** A favourite found by a search or suggested by its emoji follows its copy too: another tile once it came. */
    @Test
    void aFavouriteFoundOrSuggestedIsAnotherTileOnceItsCopyCame() {
        MediaLibrary.Item laughing = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/lejos", "image/png", 8, 8,
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().set("fi.mau.bridged_sticker",
                        com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("emoji", "😂")));
        svc.missing = java.util.Set.of(laughing.url());
        picks.toggleFavorite(laughing);
        assertNull(suggested(laughing).preview(), "suggested, no copy yet");
        assertNull(found(laughing).preview(), "found, no copy yet");
        svc.missing = java.util.Set.of();
        assertEquals(laughing.url(), suggested(laughing).preview());
        assertEquals(laughing.url(), found(laughing).preview());
    }

    private Picks.Tile suggested(MediaLibrary.Item item) {
        return picks.suggestions(chat, "😂").tiles().stream().filter(t -> t.item().url().equals(item.url())).findFirst().orElseThrow();
    }

    private Picks.Tile found(MediaLibrary.Item item) {
        return picks.stickerTab(chat, "😂").sections().stream().filter(s -> s.id().equals("found")).flatMap(s -> s.tiles().stream())
                .filter(t -> t.item().url().equals(item.url())).findFirst().orElseThrow();
    }

    @Test
    void aProvidersGifsTileLoadsItsPreviewAndIsSeenBigAsItself() {
        MediaLibrary.Item gif = new Gif("p", "1", "cat", "https://p/s.gif", "https://p/g.mp4", "https://p/g.gif", 10, 10).item();
        assertEquals("https://p/s.gif", new MediaTabs(picks, url -> false, url -> true).said(chat, List.of(new Picks.Sticker(gif, "cat"))).get(0).picture().mediaUrl());
        assertEquals("https://p/g.mp4", picks.media(gif).mediaUrl());
        assertEquals(app.unichat.model.MessageType.STICKER, picks.media(sticker).type());
    }

    @Test
    void theStickersTabListsTheSetsEachOpenOnlyInThisWindowWithItsStickersSaid() {
        Picks.MediaTab closed = picks.stickerTab(chat, "");
        assertEquals(I18n.t("sticker.sets"), closed.setsTitle());
        Picks.SetSection set = closed.sets().get(0);
        assertFalse(set.open());
        assertEquals(I18n.t("sticker.setClosedA11y", set.title()), set.a11y());
        assertEquals(List.of(), set.tiles());
        picks.openSet(set.url());
        Picks.SetSection open = picks.stickerTab(chat, "").sets().get(0);
        assertTrue(open.open());
        assertEquals(I18n.t("sticker.setOpenA11y", set.title()), open.a11y());
        assertTrue(open.loading() ? open.notice().equals(I18n.t("sticker.setLoading")) : !open.tiles().isEmpty(), open.toString());
        assertFalse(views.composing().picks("other").stickerTab(chat, "").sets().get(0).open(), "another window's tab has it closed");
        picks.closeSet(set.url());
        assertFalse(picks.stickerTab(chat, "").sets().get(0).open());
        assertEquals(List.of(), picks.stickerTab(chat, "cat").sets(), "a search shows only what it found");
    }

    @Test
    void theSuggestionsCarryTheirTilesSaidInTheChat() {
        MediaLibrary.Item laughing = new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/l", "image/png", 8, 8,
                com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().set("fi.mau.bridged_sticker",
                        com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode().put("emoji", "😂")));
        picks.toggleFavorite(laughing);
        Picks.Suggested s = picks.suggestions(chat, "😂");
        assertFalse(s.tiles().isEmpty(), s.toString());
        assertEquals(s.stickers().size(), s.tiles().size(), "one tile each");
        assertEquals(I18n.t("library.tileSend", s.stickers().get(0).what()), s.tiles().get(0).a11y());
        assertEquals("mxc://s/l", s.tiles().get(0).picture().mediaUrl(), "the favourite first");
        assertEquals(List.of(), picks.suggestions(chat, "hola").tiles());
    }
}
