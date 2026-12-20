package app.unichat.model;

import app.unichat.support.Urls;

import java.util.LinkedHashSet;
import java.util.Set;

/** What saving a message's links takes. */
public final class MessageLinks {
    private MessageLinks() {}

    /** The links in what it says, and the page a reel shown as a picture points to: what saving a message's links takes. */
    public static Set<String> of(Message m) {
        Set<String> out = new LinkedHashSet<>(Urls.in(m.body()));
        // A video that came with its page (Instagram's reels) is that page's video: downloading the page again saved
        // the same reel twice, the second one in VP9, which a Mac doesn't open.
        String page = m.externalUrl();
        if (page != null && page.startsWith("http") && m.type() != app.unichat.model.MessageType.VIDEO) out.add(page);
        // The same page in its text too (a reel one sends comes back as its video, its link written out): that's the
        // video it already is, and every reel was saved twice.
        if (m.type() == app.unichat.model.MessageType.VIDEO && page != null) out.removeIf(u -> Urls.samePage(u, page));
        return out;
    }
}
