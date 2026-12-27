package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Range;
import app.unichat.support.I18n;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.util.ArrayList;
import java.util.List;

/** Ajustes → Apariencia: the language, the theme and accent, the list, and writing. */
final class AppearancePage implements PageMaker {
    /** The accents offered, and each one's name (a colour's code says nothing to a screen reader). */
    private static final List<String> ACCENTS = List.of("#5B5BD6", "#0090FF", "#12A594", "#46A758", "#F76B15", "#E5484D", "#D6409F",
            "#8E4EC6", "#1C2024");
    private static final List<String> ACCENT_NAMES = List.of("indigo", "blue", "teal", "green", "orange", "red", "pink", "purple",
            "graphite");
    /** The text size: from the smallest to the largest the windows draw, a twentieth at a time. */
    private static final Range TEXT_SIZE = new Range(Preferences.MIN_FONT_SCALE, Preferences.MAX_FONT_SCALE, 0.05);

    @Override public String id() { return "appearance"; }

    @Override public String titleKey() { return "settings.nav.appearance"; }

    @Override public boolean listed() { return true; }

    @Override
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "an accent colour in hex from our own list")
    public Drawn draw(Context c) {
        Preferences s = Core.preferences();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.group(I18n.t("settings.appearance.groupLanguage"));
        f.choice("appearance.language", I18n.t("settings.appearance.language"), I18n.t("settings.appearance.languageHelp"),
                languages(), s.language(), code -> {
                    s.setLanguage(code);
                    I18n.use(code); // every window hears the new language in its look
                });
        f.group(I18n.t("settings.appearance.groupTheme"));
        f.choice("appearance.theme", I18n.t("settings.appearance.mode"), I18n.t("settings.appearance.modeHelp"), themes(),
                s.theme().name(), t -> s.setTheme(Preferences.Theme.valueOf(t)));
        f.choice("appearance.accent", I18n.t("settings.appearance.accent"), "", accents(),
                ACCENTS.stream().filter(a -> a.equalsIgnoreCase(s.accent())).findFirst().orElse(""), s::setAccent);
        f.group(I18n.t("settings.appearance.groupList"));
        textSize(f, "appearance.textSize", I18n.t("settings.appearance.textSizeHelp", app.unichat.service.KeyMap.ROLE.zoomKeys()));
        f.toggle("appearance.compact", I18n.t("settings.appearance.compact"), I18n.t("settings.appearance.compactHelp"),
                s.compactList(), s::setCompactList);
        f.toggle("appearance.badges", I18n.t("settings.appearance.badges"), I18n.t("settings.appearance.badgesHelp"),
                s.showNetworkBadges(), s::setShowNetworkBadges);
        f.group(I18n.t("settings.appearance.groupWriting"));
        f.toggle("appearance.enterSends", I18n.t("settings.appearance.enterSends"),
                I18n.t("settings.appearance.enterSendsHelp", app.unichat.service.KeyMap.ROLE.sendsWithoutEnter()), s.sendOnEnter(), s::setSendOnEnter);
        f.toggle("appearance.suggestStickers", I18n.t("settings.appearance.suggestStickers"),
                I18n.t("settings.appearance.suggestStickersHelp"), s.suggestStickers(), s::setSuggestStickers);
        f.toggle("appearance.forwardWho", I18n.t("settings.appearance.forwardWho"), I18n.t("settings.appearance.forwardHelp"),
                s.forwardSaysWho(), s::setForwardSaysWho);
        f.toggle("appearance.forwardWhere", I18n.t("settings.appearance.forwardWhere"), "", s.forwardSaysWhere(), s::setForwardSaysWhere);
        f.toggle("appearance.forwardWhen", I18n.t("settings.appearance.forwardWhen"), "", s.forwardSaysWhen(), s::setForwardSaysWhen);
        return f.done();
    }

    /** The text size's slider, the same setting on Apariencia and Accesibilidad. */
    static void textSize(Form f, String id, String help) {
        Preferences s = Core.preferences();
        f.slider(id, I18n.t("settings.appearance.textSize"), help, TEXT_SIZE, s.fontScale(), s::setFontScale);
    }

    /** A plain option, said as it reads. */
    static Option option(String id, String label) { return new Option(id, label, label, ""); }

    private static List<Option> languages() {
        List<Option> all = new ArrayList<>(List.of(option(I18n.AUTO, I18n.t("language.auto"))));
        for (String code : I18n.available()) all.add(option(code, I18n.nativeName(code)));
        return all;
    }

    private static List<Option> themes() {
        return List.of(option(Preferences.Theme.SYSTEM.name(), I18n.t("settings.option.system")),
                option(Preferences.Theme.LIGHT.name(), I18n.t("settings.theme.light")),
                option(Preferences.Theme.DARK.name(), I18n.t("settings.theme.dark")));
    }

    private static List<Option> accents() {
        List<Option> all = new ArrayList<>();
        for (int i = 0; i < ACCENTS.size(); i++) {
            String name = I18n.t("settings.appearance.accent." + ACCENT_NAMES.get(i));
            all.add(new Option(ACCENTS.get(i), name, I18n.t("settings.appearance.accentColor", name), ACCENTS.get(i)));
        }
        return all;
    }
}
