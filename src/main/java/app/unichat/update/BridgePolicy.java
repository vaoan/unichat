package app.unichat.update;

import app.unichat.api.BridgeReleases.Installed;
import app.unichat.api.BridgeReleases.Outdated;
import app.unichat.api.Release;
import app.unichat.support.AppVersion;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * The rules of the bridges' release check, with no network or settings. "Newer online" is the latest release of the
 * bridge's upstream repository (the {@code owner/repo} versions.env pins it from: {@code mautrix/whatsapp}), compared
 * with the tag installed here. A bridge Unichat builds itself ({@code v0.2612.0+natives-7}: its upstream tag plus our
 * patches) counts as that tag, so a new upstream release is told even while our build of the older one is current.
 * Only a plain version is offered ({@code v0.2701.0}): a pre-release or a tag that isn't a version is nothing, and so is
 * a bridge pinned at a commit, which has no version to compare.
 */
final class BridgePolicy {
    /** {@code owner/name} as GitHub writes them, with no way up or out of {@code /repos/}. */
    private static final Pattern REPO = Pattern.compile("[A-Za-z0-9_-][A-Za-z0-9_.-]{0,99}/[A-Za-z0-9_-][A-Za-z0-9_.-]{0,99}");
    /** A release's tag as offered: numbers only, as mautrix tags them. */
    private static final Pattern VERSION = Pattern.compile("v?\\d{1,9}(\\.\\d{1,9}){0,3}");

    private BridgePolicy() {}

    /** Whether {@code repo} is a repository's {@code owner/name}, safe in GitHub's API address. */
    static boolean repo(String repo) {
        return REPO.matcher(repo).matches() && !repo.contains("..");
    }

    /** Where {@code repo}'s releases are listed. */
    static String releases(String repo) {
        return "https://github.com/" + repo + "/releases";
    }

    /**
     * The latest release in GitHub's answer for {@code repo}, or null when it isn't one or isn't a plain version. Its page
     * is made from the tag, never taken from the answer: a page an answer names could lead anywhere on GitHub.
     */
    static @Nullable Release parse(String json, String repo) {
        Release r = UpdatePolicy.parse(json, releases(repo));
        return r == null ? null : release(repo, r.version());
    }

    /** {@code repo}'s release {@code tag} and its page, or null for a tag that isn't a plain version. */
    static @Nullable Release release(String repo, String tag) {
        return VERSION.matcher(tag).matches() ? new Release(tag, releases(repo) + "/tag/" + tag) : null;
    }

    /** The bridges in {@code installed} older than the latest release {@code known} for each (null: none known), by name. */
    static List<Outdated> outdated(List<Installed> installed, Function<Installed, @Nullable Release> known) {
        return installed.stream().map(i -> outdated(i, known.apply(i))).filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparing(Outdated::bridge)).toList();
    }

    private static @Nullable Outdated outdated(Installed i, @Nullable Release latest) {
        String version = tag(i.version());
        if (latest == null || !VERSION.matcher(version).matches() || !AppVersion.isNewer(latest.version(), version)) return null;
        return new Outdated(i.bridge(), version, latest.version(), latest.url());
    }

    /** The upstream tag of what's installed: Unichat's own build is recorded {@code <tag>+<natives tag>}. */
    private static String tag(String version) {
        int plus = version.indexOf('+');
        return (plus < 0 ? version : version.substring(0, plus)).strip();
    }
}
