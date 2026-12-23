package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.GifConversion;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.codec.Ffmpeg;
import app.unichat.codec.WebmStickers;
import app.unichat.support.Errors;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;

/**
 * Ajustes → Redes → "Conversor de video y audio": ffmpeg, said for what it is, its state at a glance (ready and which
 * one, missing, or installed when first needed) and, when missing, one button with the size and the install's progress.
 * Installing is the core's: every window shows how far it has gone.
 */
public final class ConverterGroup {
    /** What the state line says. */
    enum State { READY_OWN, READY_OURS, WILL_INSTALL, MISSING, NO_DOWNLOAD }

    /** The converter on this computer; tests put their own. */
    public interface Converter {
        @Nullable Path find();

        boolean ours(@Nullable Path found);

        boolean canInstall();

        boolean auto();

        void setAuto(boolean on);

        long downloadSize();

        void install(DoubleConsumer progress) throws Exception; // NOPMD: SignatureDeclareThrowsException, ffmpeg's download fails as it does
    }

    /** ffmpeg, as Unichat finds and installs it. */
    static final Converter FFMPEG = new Converter() {
        @Override public @Nullable Path find() { return Ffmpeg.find(); }
        @Override public boolean ours(@Nullable Path found) { return Ffmpeg.downloadedByUnichat(found); }
        @Override public boolean canInstall() { return Ffmpeg.canInstall(); }
        @Override public boolean auto() { return Ffmpeg.autoInstall(); }
        @Override public void setAuto(boolean on) { Ffmpeg.setAutoInstall(on); }
        @Override public long downloadSize() { return Ffmpeg.downloadSize(); }
        @Override public void install(DoubleConsumer progress) throws Exception { var _ = Ffmpeg.install(progress); }
    };

    private static volatile Converter converter = FFMPEG; // a seam tests swap

    /** How far the install has gone, from 0 to 1; null while none runs. */
    private volatile @Nullable Double installing;
    private volatile @Nullable String failed;

    /** The converter used now. */
    public static Converter converter() { return converter; }

    /** {@code c} is the converter from now (a test's, then the one before). */
    public static void use(Converter c) { converter = c; }

    static State state(@Nullable Path found, boolean ours, boolean canInstall, boolean auto) {
        if (found != null) return ours ? State.READY_OURS : State.READY_OWN;
        if (!canInstall) return State.NO_DOWNLOAD;
        return auto ? State.WILL_INSTALL : State.MISSING;
    }

    void add(Form f, Context c) {
        Converter cv = converter;
        String size = Formats.fileSize(cv.downloadSize());
        f.group(I18n.t("settings.converter.group"), I18n.t("settings.converter.why"));
        Path found = cv.find();
        State s = state(found, cv.ours(found), cv.canInstall(), cv.auto());
        boolean ready = s == State.READY_OWN || s == State.READY_OURS;
        Double going = installing;
        String why = failed;
        String line = going != null ? I18n.t("settings.networks.downloading")
                : why != null ? I18n.t("settings.networks.installFailed", why)
                : switch (s) {
                    case READY_OWN -> I18n.t("settings.converter.readyOwn", found);
                    case READY_OURS -> I18n.t("settings.converter.readyOurs");
                    case WILL_INSTALL -> I18n.t("settings.converter.willInstall", size);
                    case MISSING -> I18n.t("settings.converter.missing");
                    case NO_DOWNLOAD -> I18n.t("settings.converter.noDownload");
                };
        f.text("converter.state", line, "", ready ? Tone.OK : why != null ? Tone.ERROR : Tone.WARNING);
        if (going != null) {
            f.progress("converter.progress", I18n.t("settings.networks.downloading"), going);
        } else if (!ready && cv.canInstall()) {
            f.button("converter.install", I18n.t("settings.converter.installNow", size), Tone.PLAIN, () -> install(cv, c));
        }
        f.toggle("converter.auto", I18n.t("settings.converter.auto"), I18n.t("settings.converter.autoHelp", size), cv.auto(), cv::setAuto);
        GifConversion g = Core.gifConversion();
        f.toggle("converter.gifs", I18n.t("settings.converter.gifs"), I18n.t("settings.converter.gifsHelp"), g.on(), g::setOn);
        f.numbers("converter.gifLongest", I18n.t("settings.converter.gifLongest"), I18n.t("settings.converter.gifLongestHelp"),
                GifConversion.LONGEST_CHOICES, sec -> sec == GifConversion.NO_LIMIT ? I18n.t("settings.converter.noLimit")
                        : I18n.t("settings.converter.seconds", sec), g.longestSeconds(), g::setLongestSeconds);
        f.numbers("converter.gifMb", I18n.t("settings.converter.gifMb"), I18n.t("settings.converter.gifMbHelp"),
                GifConversion.MB_CHOICES, mb -> mb + " MB", g.maxMb(), g::setMaxMb);
        f.numbers("converter.gifSide", I18n.t("settings.converter.gifSide"), I18n.t("settings.converter.gifSideHelp"),
                GifConversion.SIDE_CHOICES, px -> px + " px", g.largestSide(), g::setLargestSide);
    }

    @SuppressWarnings("PMD.UnusedAssignment") // read by the next draw, on any thread: the install runs on its own
    private CompletableFuture<String> install(Converter cv, Context c) {
        installing = 0.0;
        failed = null;
        c.changed().run();
        WebmStickers.WORKER.execute(() -> {
            try {
                cv.install(done -> {
                    installing = done;
                    c.changed().run();
                });
            } catch (Exception e) {
                failed = Errors.message(e);
            } finally {
                installing = null;
                c.changed().run();
            }
        });
        return CompletableFuture.completedFuture("");
    }
}
