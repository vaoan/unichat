package app.unichat.service;

import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.api.Release;
import app.unichat.model.Network;
import app.unichat.support.I18n;

import java.util.List;
import java.util.stream.Collectors;

/**
 * What every window says of the bridges with a newer release out ({@link app.unichat.api.BridgeReleases}): the line on
 * the rail's gear and each row of Ajustes → Redes, in the person's language.
 */
public final class BridgeUpdateTexts {
    /** The gear's mark while a bridge is behind: the one badge that isn't a count. */
    public static final String MARK = "!";

    private BridgeUpdateTexts() {}

    /** A bridge as people know it: its network's name ({@code facebook} is Messenger), or its own name for none. */
    public static String name(String bridge) {
        Network n = Network.fromProtocolId(bridge);
        return n == null ? bridge : n.displayName();
    }

    /** The gear's line for {@code outdated}: which bridges, and where they're listed; "" for none. */
    public static String gear(List<Outdated> outdated) {
        if (outdated.isEmpty()) return "";
        String names = outdated.stream().map(o -> name(o.bridge())).collect(Collectors.joining(", "));
        return I18n.n("rail.bridgeUpdates", outdated.size(), names);
    }

    /** A row of the list: the bridge, its version here and the one out. */
    public static String row(Outdated o) {
        return I18n.t("settings.networks.bridgeRow", name(o.bridge()), shown(o.installed()), shown(o.available()));
    }

    /** What a screen reader says of the row: the same, in words, and that it opens the release's page. */
    public static String rowA11y(Outdated o) {
        return I18n.t("settings.networks.bridgeRowA11y", name(o.bridge()), shown(o.installed()), shown(o.available()));
    }

    private static String shown(String version) { return new Release(version, "").shown(); }
}
