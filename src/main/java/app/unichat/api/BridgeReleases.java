package app.unichat.api;

import java.util.List;

/**
 * Whether a newer release of a bridge this computer runs is out (the "!" on the rail's gear, Ajustes → Redes). Only
 * told, never installed: Unichat brings new bridges with its own updates.
 */
@CoreOnly
public interface BridgeReleases {
    /** Nothing to tell: until the app sets the real one, and in tests. */
    BridgeReleases NONE = new BridgeReleases() {
        @Override public List<Outdated> outdated() { return List.of(); }
        @Override public void settingChanged() { /* nothing to look at */ }
        @Override public void addListener(Runnable l) { /* never changes */ }
        @Override public void removeListener(Runnable l) { /* never changes */ }
    };

    /** A bridge on this computer: its name in versions.env ({@code whatsapp}), its upstream {@code owner/repo}, its version. */
    record Installed(String bridge, String repo, String version) {}

    /** A bridge whose {@code installed} version is older than the {@code available} one, published at {@code url}. */
    record Outdated(String bridge, String installed, String available, String url) {}

    /** The bridges installed here with a newer release out, by name; empty while checks are off or nothing is known. */
    List<Outdated> outdated();

    /** After Ajustes → Privacidad's "Check for updates" changed: hides or looks again. */
    void settingChanged();

    /** Hears each change of {@link #outdated}, on any thread. */
    void addListener(Runnable l);

    void removeListener(Runnable l);
}
