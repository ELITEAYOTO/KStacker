package me.krunsh.kstacker.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.bukkit.configuration.MemoryConfiguration;
import org.junit.Test;

public class ConfigManagerDirectDropTest {

    @Test
    public void absentKeyIsFailClosed() {
        assertFalse(ConfigManager.readDirectDropEnabled(
                new MemoryConfiguration()));
    }

    @Test
    public void onlyExplicitBooleanTrueEnablesFastPath() {
        MemoryConfiguration config = new MemoryConfiguration();
        config.set("items.direct-drop.enabled", true);
        assertTrue(ConfigManager.readDirectDropEnabled(config));

        config.set("items.direct-drop.enabled", false);
        assertFalse(ConfigManager.readDirectDropEnabled(config));

        config.set("items.direct-drop.enabled", "true");
        assertFalse(ConfigManager.readDirectDropEnabled(config));
    }

    @Test
    public void radiusPreservesDocumentedDomain() {
        assertEquals(-1, ConfigManager.sanitizeDirectDropMergeRadius(-99));
        assertEquals(-1, ConfigManager.sanitizeDirectDropMergeRadius(-1));
        assertEquals(0, ConfigManager.sanitizeDirectDropMergeRadius(0));
        assertEquals(7, ConfigManager.sanitizeDirectDropMergeRadius(7));
    }
}
