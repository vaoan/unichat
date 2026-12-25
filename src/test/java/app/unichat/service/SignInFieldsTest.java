package app.unichat.service;

import app.unichat.Present;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.SignIns;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a bridge's field asks, checked and cleaned by the core before it goes, the same for every window. */
class SignInFieldsTest {
    private static BridgeSignIn.Field field(String type, @Nullable String pattern) {
        return new BridgeSignIn.Field(type, "f", "Field", "", null, false, pattern, List.of());
    }

    @Test
    void aPhoneIsCleanedThenNeedsItsCountryCode() {
        BridgeSignIn.Field phone = field("phone_number", null);
        assertEquals("+573001234567", SignInFields.cleaned(phone, " +57 (300) 123-4567 "));
        assertEquals(I18n.t("login.pane.phoneFormat"), SignInFields.invalid(phone, "3001234567"));
        assertNull(SignInFields.invalid(phone, "+573001234567"));
        assertEquals(" a b ".strip(), SignInFields.cleaned(field("text", null), " a b "), "only a phone loses its spaces");
        assertTrue(Present.of(SignInFields.invalid(field("password", null), "")).startsWith("Completa"));
    }

    @Test
    void aPatternJavaCantReadIsLeftToTheBridge() {
        assertNull(SignInFields.invalid(field("token", "(?<x"), "1"));
        assertNotNull(SignInFields.invalid(field("2fa_code", "^[0-9]{5}$"), "12a45"));
        assertNull(SignInFields.invalid(field("2fa_code", "^[0-9]{5}$"), "12345"));
    }

    @Test
    void eachFieldTypeHasItsInputAndPlaceholder() {
        BridgeSignIn.Field code = field("2fa_code", "^[0-9]{4}$");
        assertEquals(SignIns.Input.CODE, SignInFields.input(code));
        assertEquals("1234", SignInFields.placeholder(code));
        assertEquals("123456", SignInFields.sampleDigits(null));
        assertEquals(SignIns.Input.PHONE, SignInFields.input(field("phone_number", null)));
        assertEquals("+57 300 123 4567", SignInFields.placeholder(field("phone_number", null)));
        assertEquals(SignIns.Input.PASSWORD, SignInFields.input(field("password", null)));
        assertEquals(SignIns.Input.EMAIL, SignInFields.input(field("email", null)));
        assertEquals(I18n.t("login.field.emailExample"), SignInFields.placeholder(field("email", null)));
        assertEquals(SignIns.Input.TEXT, SignInFields.input(field("username", null)));
        assertEquals(SignIns.Input.TEXT, SignInFields.input(field("select", null)), "a list with nothing in it is typed");
        BridgeSignIn.Field select = new BridgeSignIn.Field("select", "f", "Field", "", null, true, null, List.of("a", "b"));
        assertEquals(SignIns.Input.CHOICE, SignInFields.input(select));
        assertEquals(I18n.t("login.field.optional", SignInCopy.fieldLabel(select)), SignInFields.label(select));
        assertEquals("", SignInFields.placeholder(select));
    }
}
