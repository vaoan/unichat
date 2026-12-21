package app.unichat.wire;

import app.unichat.support.I18n;

/** The person's language for a window on the wire: each text by its key, as {@link I18n} gives it here. */
public interface Texts {
    String text(String key);

    /** The language the texts are in ({@code "es"}, {@code "en"}). */
    String language();

    /** The core's own. */
    Texts CORE = new Texts() {
        @Override public String text(String key) { return I18n.t(key); }

        @Override public String language() { return I18n.locale().getLanguage(); }
    };
}
