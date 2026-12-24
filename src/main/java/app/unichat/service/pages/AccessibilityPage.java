package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;
import app.unichat.support.KeyNames;
import app.unichat.support.Speech;
import app.unichat.support.SystemLook;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static app.unichat.service.pages.AppearancePage.option;

/** Ajustes → Accesibilidad: seeing, motion, hearing, and screen readers. The voice is tried in the core. */
final class AccessibilityPage implements PageMaker {
    @Override public String id() { return "accessibility"; }

    @Override public String titleKey() { return "settings.nav.accessibility"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Preferences s = Core.preferences();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.group(I18n.t("settings.a11y.groupVision"));
        AppearancePage.textSize(f, "a11y.textSize", I18n.t("settings.a11y.textSizeHelp", KeyNames.zoomKeys()));
        f.choice("a11y.contrast", I18n.t("settings.a11y.contrast"), I18n.t("settings.a11y.contrastHelp", system(SystemLook.highContrast())),
                modes(), s.highContrast().name(), m -> s.setHighContrast(Preferences.Mode.valueOf(m)));
        f.toggle("a11y.readableFont", I18n.t("settings.a11y.readableFont"), I18n.t("settings.a11y.readableFontHelp"),
                s.readableFont(), s::setReadableFont);
        f.toggle("a11y.spacing", I18n.t("settings.a11y.spacing"), I18n.t("settings.a11y.spacingHelp"), s.wideSpacing(), s::setWideSpacing);
        f.group(I18n.t("settings.a11y.groupMotion"));
        f.choice("a11y.motion", I18n.t("settings.a11y.motion"), I18n.t("settings.a11y.motionHelp", system(SystemLook.reducedMotion())),
                modes(), s.reduceMotion().name(), m -> s.setReduceMotion(Preferences.Mode.valueOf(m)));
        f.toggle("a11y.focus", I18n.t("settings.a11y.focus"), I18n.t("settings.a11y.focusHelp"), s.strongFocus(), s::setStrongFocus);
        f.toggle("a11y.actions", I18n.t("settings.a11y.actions"), I18n.t("settings.a11y.actionsHelp"),
                s.alwaysShowMessageActions(), s::setAlwaysShowMessageActions);
        f.group(I18n.t("settings.a11y.groupAudio"));
        f.toggle("a11y.speak", I18n.t("settings.a11y.speak"), I18n.t("settings.a11y.speakHelp"), s.speakMessages(), s::setSpeakMessages)
                .a11y(I18n.t("settings.a11y.speakAccessible"));
        f.button("a11y.testVoice", I18n.t("settings.a11y.testVoice"), Tone.PLAIN, () -> {
            Speech.say(I18n.t("settings.a11y.testVoiceSample"));
            return CompletableFuture.completedFuture("");
        });
        f.group(I18n.t("settings.a11y.groupReaders"));
        f.text(I18n.t("settings.a11y.readers"), Tone.PLAIN);
        f.text(I18n.t("settings.a11y.readersHelp"), Tone.HELP);
        return f.done();
    }

    /** "System: on" or "System: off", what SYSTEM follows now. */
    private static String system(boolean on) {
        return I18n.t(on ? "settings.option.systemOn" : "settings.option.systemOff");
    }

    private static List<Option> modes() {
        return List.of(option(Preferences.Mode.SYSTEM.name(), I18n.t("settings.option.system")),
                option(Preferences.Mode.ON.name(), I18n.t("settings.option.on")),
                option(Preferences.Mode.OFF.name(), I18n.t("settings.option.off")));
    }
}
