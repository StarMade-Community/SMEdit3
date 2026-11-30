package smc.smedit.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UpdaterTest {

    @Test
    void comparesVersionsNumerically() {
        assertTrue(Updater.compare("3.0.10", "3.0.9") > 0);
        assertTrue(Updater.compare("3.1", "3.0.5") > 0);
        assertEquals(0, Updater.compare("3.0", "3.0.0"));
        assertTrue(Updater.compare("3.0.0", "3.0.1") < 0);
    }

    @Test
    void picksAssetByExtension() {
        String json = "{\"assets\":[{\"browser_download_url\":\"https://x/SMEdit-3.0.1.jar\"},"
                + "{\"browser_download_url\": \"https://x/SMEdit-3.0.1.dmg\"}]}";
        assertEquals("https://x/SMEdit-3.0.1.dmg", Updater.assetUrl(json, ".dmg"));
        assertEquals("https://x/SMEdit-3.0.1.jar", Updater.assetUrl(json, ".jar"));
        assertNull(Updater.assetUrl(json, ".msi"));
    }

    @Test
    void escapesPowerShellQuotes() {
        assertEquals("'C:\\Users\\O''Brien\\x.msi'", Updater.psq("C:\\Users\\O'Brien\\x.msi"));
    }
}
