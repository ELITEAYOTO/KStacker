package me.krunsh.kstacker.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

public class ConfigYamlCompletenessTest {

    @Test
    public void deliveredYamlContainsEveryNewLiveSetting() {
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(
                new File("src/main/resources/config.yml"));

        assertTrue(yaml.isBoolean(
                "integrations.creative-inventory-sync.enabled"));
        assertEquals(3, yaml.getInt(
                "integrations.creative-inventory-sync.guard-ticks"));
        assertEquals(48, yaml.getInt(
                "performance.chunk-restore.max-entities-per-tick"));
        assertEquals(8, yaml.getInt(
                "performance.chunk-restore.max-chunks-started-per-tick"));
        assertEquals(2.0D, yaml.getDouble(
                "performance.chunk-restore.time-budget-ms"), 0.0001D);
        assertEquals(96, yaml.getInt(
                "performance.spawn-queue.max-items-per-tick"));
        assertEquals(48, yaml.getInt(
                "performance.spawn-queue.max-mobs-per-tick"));
        assertEquals(8192, yaml.getInt(
                "performance.spawn-queue.max-pending-items"));
        assertEquals(4096, yaml.getInt(
                "performance.spawn-queue.max-pending-mobs"));
        assertEquals(1.5D, yaml.getDouble(
                "performance.spawn-queue.item-time-budget-ms"), 0.0001D);
        assertEquals(1.0D, yaml.getDouble(
                "performance.spawn-queue.mob-time-budget-ms"), 0.0001D);
        assertTrue(yaml.getBoolean("integrations.kspawner-mob-stack.enabled"));
        assertEquals(24, yaml.getInt(
                "performance.mob-periodic-merge.max-stacks-inspected-per-run"));
        assertEquals(2.0D, yaml.getDouble(
                "performance.mob-periodic-merge.time-budget-ms"), 0.0001D);
        assertEquals(256, yaml.getInt(
                "performance.direct-mob-stack.max-absorptions-per-tick"));
        assertEquals(24, yaml.getInt(
                "performance.direct-mob-stack.max-persisted-stacks-per-tick"));
        assertEquals(1.0D, yaml.getDouble(
                "performance.direct-mob-stack.persistence-time-budget-ms"), 0.0001D);
        assertEquals("sparrowmc-item", yaml.getString("items.cit.nbt-tag"));
        assertTrue(yaml.getBoolean("items.direct-drop.enabled"));
        assertEquals(2000L, yaml.getLong("items.max-stack-size"));
        assertTrue(yaml.getBoolean("items.custom-stack-sizes.enabled"));
        assertTrue(yaml.getBoolean("items.custom-stack-sizes.only-listed"));
        assertEquals(3200L, yaml.getLong(
                "items.custom-stack-sizes.values.MELON"));
        assertEquals(200L, yaml.getLong(
                "items.custom-stack-sizes.values.POPPY"));
        assertEquals(10L, yaml.getLong(
                "items.custom-stack-sizes.values.azurite_sword"));
        assertEquals(2000, yaml.getInt("mobs.max-stack-size"));
        assertTrue(yaml.getBoolean("mobs.custom-stack-sizes.enabled"));
        assertTrue(yaml.getBoolean("mobs.custom-stack-sizes.only-listed"));
        assertEquals(500, yaml.getInt(
                "mobs.custom-stack-sizes.values.BLAZE"));
        assertEquals(100, yaml.getInt(
                "mobs.custom-stack-sizes.values.COW"));
        assertTrue(yaml.getBoolean(
                "mobs.kill-behavior.keep-representative-position"));
        assertEquals(4, yaml.getInt(
                "mobs.kill-behavior.representative-anchor-ticks"));
        assertTrue(yaml.getBoolean(
                "mobs.kill-behavior.hide-temporary-mob-effects"));
    }
}
