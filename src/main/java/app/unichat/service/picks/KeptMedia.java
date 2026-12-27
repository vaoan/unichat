package app.unichat.service.picks;

import app.unichat.model.MediaLibrary;

/** What the media cache keeps whatever its limit: the saved stickers and GIFs and their previews, the core's to say. */
final class KeptMedia {
    private KeptMedia() {}

    /** The saved stickers and GIFs (and their previews) stay on disk whatever the cache's limit. */
    static void keepCached(app.unichat.service.MediaSource svc, MediaLibrary library) {
        java.util.Set<String> urls = new java.util.HashSet<>();
        for (MediaLibrary.Kind k : java.util.List.of(MediaLibrary.Kind.STICKER, MediaLibrary.Kind.GIF)) {
            for (MediaLibrary.Item i : library.favorites(k)) add(urls, i);
            for (MediaLibrary.Item i : library.recents(k)) add(urls, i);
        }
        svc.keepCached(urls);
        java.util.Set<String> favorites = new java.util.HashSet<>();
        for (MediaLibrary.Kind k : java.util.List.of(MediaLibrary.Kind.STICKER, MediaLibrary.Kind.GIF)) {
            for (MediaLibrary.Item i : library.favorites(k)) add(favorites, i);
        }
        svc.keepSaved(favorites);
    }

    private static void add(java.util.Set<String> urls, MediaLibrary.Item i) {
        urls.add(i.url());
        String preview = app.unichat.model.Gif.preview(i);
        if (preview != null) urls.add(preview);
    }
}
