package app.unichat.service;

import app.unichat.model.FileNames;
import app.unichat.model.Gif;
import app.unichat.model.LinkMedia;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;

/**
 * Media that isn't a message, as the core describes it to a window the way a chat's media is (a {@link Message}), so it
 * loads, plays and saves the same: a library item, the picture its tile shows, what a web link holds, and the name a
 * file is saved under. One copy of these rules, the core's; windows draw what they give. Pure, tested.
 */
public final class MediaStandIns {
    private MediaStandIns() {}

    /**
     * {@code i} as a chat's media: a sticker as one, a GIF or emoji as a picture. A GIF says it is one
     * ({@code fi.mau.gif}, as bridges mark it), so one saved as an MP4 opens as the moving picture it is
     * ({@code Message.isMovingPicture}), not as a video with controls.
     */
    public static Message library(MediaLibrary.Item i) {
        Message m = new Message("lib-" + i.url(), "", "", "", false, Instant.EPOCH);
        m.setType(i.kind() == MediaLibrary.Kind.STICKER ? MessageType.STICKER : MessageType.IMAGE);
        m.setMediaUrl(i.url());
        m.setMimeType(i.mime());
        m.setSize(i.width(), i.height());
        if (i.kind() == MediaLibrary.Kind.GIF) m.setMediaInfo(JsonNodeFactory.instance.objectNode().put("fi.mau.gif", true));
        return m;
    }

    /**
     * What {@code i}'s tile shows: a provider's GIF (itself on the web) its preview, a still or small GIF on the
     * provider's server, loaded through the media service so it's on disk from then on; anything else itself. One saved
     * from a chat is on the server: a preview its info names is a stranger's address, never fetched (security review).
     */
    public static Message tile(MediaLibrary.Item i) {
        boolean providers = i.kind() == MediaLibrary.Kind.GIF && i.url().regionMatches(true, 0, "https://", 0, "https://".length());
        String preview = providers ? Gif.preview(i) : null;
        if (preview == null || !preview.startsWith("http")) return library(i);
        return library(new MediaLibrary.Item(MediaLibrary.Kind.STICKER, preview, "image/gif", i.width(), i.height(), null));
    }

    /**
     * What a web link holds as a message of {@code chatId} would show it: its sound, or its video ({@code gif}: one that
     * plays by itself, muted and looping), {@code width} by {@code height} (0: unknown), named by its address.
     */
    public static Message link(LinkMedia lm, String chatId, int width, int height, boolean gif, Instant now) {
        Message m = new Message(lm.url(), chatId, "", null, false, now);
        m.setSize(width, height);
        m.setMediaUrl(lm.url());
        m.setMimeType(lm.mimeType());
        m.setFileSize(lm.size());
        m.setFileName(nameOf(lm.url()));
        if (lm.kind() == LinkMedia.Kind.AUDIO) {
            m.setType(MessageType.AUDIO);
            return m;
        }
        m.setType(MessageType.VIDEO);
        m.setMediaInfo(JsonNodeFactory.instance.objectNode().put("fi.mau.gif", gif));
        return m;
    }

    /**
     * The name an address gives a file: its last part, decoded ({@code +} kept), without its query; the address when it
     * has none; as written when a stranger's escapes aren't ones ({@code %zz}), which threw before the player was drawn.
     */
    static String nameOf(String url) {
        int end = url.length();
        int query = url.indexOf('?');
        int fragment = url.indexOf('#');
        if (query >= 0) end = query;
        if (fragment >= 0) end = Math.min(end, fragment);
        // Cut by index, never a regex: ".*/" over a stranger's 60 000 characters took seconds a call (security review).
        String name = url.substring(url.lastIndexOf('/', end - 1) + 1, end);
        if (name.isBlank()) return url;
        try {
            return URLDecoder.decode(name.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException notEscaped) {
            return name;
        }
    }

    /** A safe name to save {@code m}'s file under, its date in {@code zone} ({@link FileNames#forMessage}). */
    public static String saveName(Message m, ZoneId zone) {
        return FileNames.forMessage(m, zone);
    }

    /** A safe name to save the picture at {@code url} (in a message's HTML: no message of its own) under, as seen {@code now}. */
    public static String pictureName(String url, Instant now, ZoneId zone) {
        Message holder = new Message(url, "", "", null, false, now);
        holder.setType(MessageType.IMAGE);
        holder.setMediaUrl(url);
        return FileNames.forMessage(holder, zone);
    }
}
