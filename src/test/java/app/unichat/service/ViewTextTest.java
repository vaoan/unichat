package app.unichat.service;

import app.unichat.api.SettingsPages;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertSame;

/** A screen said again with a problem, a status or a site to open is the same screen: what it drew stays. */
class ViewTextTest {
    private final ViewText text = new ViewText(Network.TELEGRAM);

    @Test
    void aScreenSaidAgainKeepsItsItems() {
        SettingsPages.Group keys = new SettingsPages.Group("Telegram", "", false, List.of());
        SignIns.View v = text.keys(keys);
        assertSame(keys, text.problem(v, "wrong", null).keys());
        assertSame(keys, text.sending(v, "on its way").keys());
        assertSame(keys, text.withEmbed(v, new SignIns.Embed(SignIns.Embed.Mode.TOKEN, Network.DISCORD, null)).keys());
    }
}
