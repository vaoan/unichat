package app.unichat.gif;

import app.unichat.api.GifProviderInfo;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window's GIF search: every known provider listed, the ones on read from the settings at each search. */
class GifProvidersRoleTest {
    @AfterEach
    void off() {
        for (GifProviders.Known k : GifProviders.known()) {
            // Unset, not empty: the keys travel in the vault's secrets, and the test data folder keeps them between runs.
            Settings.get().clear("gif." + k.id() + ".enabled");
            Settings.get().clear("gif." + k.id() + ".key");
        }
    }

    @Test
    void everyKnownProviderIsListedWithItsKeyPage() {
        List<GifProviderInfo> listed = GifProviders.ROLE.providers();
        assertEquals(GifProviders.known().stream().map(GifProviders.Known::id).toList(), listed.stream().map(GifProviderInfo::id).toList());
        assertTrue(listed.stream().allMatch(p -> p.keyUrl().startsWith("https://")), listed.toString());
    }

    @Test
    void withNoneOnNothingIsSearchedAndNothingComes() {
        off();
        assertEquals(0, GifProviders.ROLE.active());
        assertEquals(List.of(), GifProviders.ROLE.search("cat", 10));
        assertEquals(List.of(), GifProviders.ROLE.trending(10));
    }

    @Test
    void oneTurnedOnWithItsKeyCountsAtTheNextSearch() {
        GifProviders.Known first = GifProviders.known().getFirst();
        Settings.get().set("gif." + first.id() + ".enabled", "true");
        Settings.get().set("gif." + first.id() + ".key", "a-key");
        assertEquals(1, GifProviders.ROLE.active());
    }
}
