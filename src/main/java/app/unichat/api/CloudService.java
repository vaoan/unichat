package app.unichat.api;

import org.jspecify.annotations.Nullable;

/** The services with a known address; any other WebDAV is {@code OTHER}, its address typed by the person. */
public enum CloudService {
    /** Signed in through the browser (the browser): works with two-step verification; {@code url} is its API host. */
    PCLOUD(null),
    /** Signed in through the browser (the browser); {@code secret} is the lasting permission. */
    DROPBOX(null),
    ICEDRIVE("https://webdav.icedrive.io"),
    OTHER(null);

    /** Null where the person types it, or none is needed. */
    public final @Nullable String url;

CloudService(@Nullable String url) {
        this.url = url;
    }
}
