package app.unichat.service;

import app.unichat.api.BridgeReleases;
import app.unichat.api.Core;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Settings from another computer (the cloud) reach the bridges' releases too: "Check for updates" turned off there hides the mark here. */
class SettingsAdoptedBridgesTest {
    private final BridgeReleases before = Core.bridgeReleases();

    @AfterEach
    void back() { Core.use(before); }

    @Test
    void adoptedSettingsAreToldToTheBridgesReleases() {
        FakeBridgeReleases bridges = new FakeBridgeReleases();
        Core.use(bridges);
        SettingsAdopted.apply();
        assertEquals(1, bridges.settingChanges());
    }
}
