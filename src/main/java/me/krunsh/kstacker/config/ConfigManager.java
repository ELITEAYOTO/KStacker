package me.krunsh.kstacker.config;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;

import me.krunsh.kstacker.KStacker;

/**
 * Gestionnaire de configuration pour KStacker
 * Charge et expose toutes les valeurs de config.yml
 */
public class ConfigManager {

    private final KStacker plugin;
    
    // General
    private boolean debug;
    private int displayUpdateInterval;
    
    // Items
    private boolean itemStackingEnabled;
    private int itemMergeRadius;
    private boolean itemDirectDropEnabled;
    private int itemDirectDropMergeRadius;
    private long itemMaxStackSize;
    private boolean itemCustomStackSizesEnabled;
    private boolean itemCustomStackSizesOnlyListed;
    private Map<String, Long> itemCustomStackSizes;
    private String itemDisplayFormat;
    private boolean autoBlacklistDurability;
    private boolean autoBlacklistEnchanted;
    private boolean autoBlacklistCustomMeta;
    private Set<Material> itemBlacklist;
    private Set<String> itemNbtBlacklist;
    private boolean citEnabled;
    private String citNbtTag;
    private Map<String, String> citNames;
    private Map<String, String> customBlockNames;
    
    // Mobs
    private boolean mobStackingEnabled;
    private int mobMergeRadius;
    private int mobMaxStackSize;
    private boolean mobCustomStackSizesEnabled;
    private boolean mobCustomStackSizesOnlyListed;
    private Map<String, Integer> mobCustomStackSizes;
    private String mobDisplayFormat;
    private boolean mobDisableAI;
    private boolean mobKeepRepresentativePosition;
    private int mobRepresentativeAnchorTicks;
    private boolean mobHideGhostEffects;
    private boolean mobSmallToLarge;
    private int mobMergeCheckInterval;
    private boolean mobChunkWideMerge;
    private int mobChunkWideRadius;
    private boolean kSpawnerDirectMobStackEnabled;
    // Hook Kenchantement / Extra-Kill
    private boolean extraKillEnabled;
    private String extraKillNbtTag;
    private int extraKillFixed;
    private boolean mobLootPerKill;
    private int mobXpOverride;
    private Set<EntityType> mobBlacklist;
    private boolean mobIgnoreNamed;
    private boolean mobSeparateBabies;
    private boolean compareSheepColor;
    private boolean compareVillagerProfession;
    private boolean compareSlimeSize;
    private boolean compareHorseVariant;
    
    // Worlds
    private String worldsMode;
    private Set<String> worldsList;
    
    // Regions
    private boolean regionsEnabled;
    private Set<String> disabledRegions;
    
    // Integrations
    private boolean clearlagProtectMobs;
    private boolean clearlagProtectItems;
    private boolean clearlagBlockArtificialDamage;
    private int mvInventoriesDelay;
    private boolean creativeInventorySyncEnabled;
    private int creativeInventoryGuardTicks;
    
    // Performance
    private int maxMergesPerTick;
    private int spawnMaxItemsPerTick;
    private int spawnMaxMobsPerTick;
    private int spawnMaxPendingItems;
    private int spawnMaxPendingMobs;
    private long spawnItemTimeBudgetNanos;
    private long spawnMobTimeBudgetNanos;
    private int mobPeriodicMaxStacksPerRun;
    private long mobPeriodicTimeBudgetNanos;
    private int directMobMaxAbsorptionsPerTick;
    private int directMobMaxPersistedStacksPerTick;
    private long directMobPersistenceTimeBudgetNanos;
    private int chunkRestoreMaxEntitiesPerTick;
    private int chunkRestoreMaxChunksStartedPerTick;
    private long chunkRestoreTimeBudgetNanos;

    public ConfigManager(KStacker plugin) {
        this.plugin = plugin;
    }

    /**
     * Charge ou recharge la configuration
     */
    public void load() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        FileConfiguration config = plugin.getConfig();
        
        // === GENERAL ===
        debug = config.getBoolean("general.debug", false);
        displayUpdateInterval = config.getInt("general.display-update-interval", 20);
        
        // === ITEMS ===
        itemStackingEnabled = config.getBoolean("items.enabled", true);
        itemMergeRadius = Math.max(0, config.getInt("items.merge-radius", 5));
        itemDirectDropEnabled = readDirectDropEnabled(config);
        itemDirectDropMergeRadius = sanitizeDirectDropMergeRadius(
                config.getInt("items.direct-drop.merge-radius", -1));
        itemMaxStackSize = config.getLong("items.max-stack-size", 0);
        if (itemMaxStackSize <= 0) itemMaxStackSize = Long.MAX_VALUE;
        itemCustomStackSizesEnabled = config.getBoolean(
                "items.custom-stack-sizes.enabled", false);
        itemCustomStackSizesOnlyListed = config.getBoolean(
                "items.custom-stack-sizes.only-listed", false);
        itemCustomStackSizes = readItemStackSizes(config.getConfigurationSection(
                "items.custom-stack-sizes.values"));
        itemDisplayFormat = color(config.getString("items.display-format", "&b{item} &7x&e{amount_formatted}"));
        
        // Auto-blacklist
        autoBlacklistDurability = config.getBoolean("items.auto-blacklist.durability-items", true);
        autoBlacklistEnchanted = config.getBoolean("items.auto-blacklist.enchanted-items", true);
        autoBlacklistCustomMeta = config.getBoolean("items.auto-blacklist.custom-meta-items", false);
        
        // Blacklist materials
        itemBlacklist = new HashSet<>();
        for (String matName : config.getStringList("items.blacklist")) {
            try {
                Material mat = Material.valueOf(matName.toUpperCase());
                itemBlacklist.add(mat);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("Material inconnu dans items.blacklist: " + matName);
            }
        }
        
        // NBT blacklist
        itemNbtBlacklist = new HashSet<>(config.getStringList("items.nbt-blacklist"));
        
        // CIT
        citEnabled = config.getBoolean("items.cit.enabled", true);
        citNbtTag = config.getString("items.cit.nbt-tag", "sparrowmc-item");
        citNames = new HashMap<>();
        ConfigurationSection citSection = config.getConfigurationSection("items.cit.names");
        if (citSection != null) {
            for (String key : citSection.getKeys(false)) {
                citNames.put(key, color(citSection.getString(key)));
            }
        }
        
        // Custom block names (MATERIAL:DATA -> display name)
        customBlockNames = new HashMap<>();
        ConfigurationSection blockNamesSection = config.getConfigurationSection("items.custom-block-names");
        if (blockNamesSection != null) {
            for (String key : blockNamesSection.getKeys(false)) {
                customBlockNames.put(key.toUpperCase(), color(blockNamesSection.getString(key)));
            }
        }
        
        // === MOBS ===
        mobStackingEnabled = config.getBoolean("mobs.enabled", true);
        mobMergeRadius = config.getInt("mobs.merge-radius", 10);
        mobMaxStackSize = Math.max(1, config.getInt("mobs.max-stack-size", 500));
        mobCustomStackSizesEnabled = config.getBoolean(
                "mobs.custom-stack-sizes.enabled", false);
        mobCustomStackSizesOnlyListed = config.getBoolean(
                "mobs.custom-stack-sizes.only-listed", false);
        mobCustomStackSizes = readMobStackSizes(config.getConfigurationSection(
                "mobs.custom-stack-sizes.values"));
        mobDisplayFormat = color(config.getString("mobs.display-format", "&c{mob} &7x&e{count}"));
        mobDisableAI = config.getBoolean("mobs.disable-ai", true);
        mobKeepRepresentativePosition = config.getBoolean(
                "mobs.kill-behavior.keep-representative-position", true);
        mobRepresentativeAnchorTicks = Math.max(1, Math.min(20, config.getInt(
                "mobs.kill-behavior.representative-anchor-ticks", 4)));
        mobHideGhostEffects = config.getBoolean(
                "mobs.kill-behavior.hide-temporary-mob-effects", true);
        
        // Merge behavior
        mobSmallToLarge = config.getBoolean("mobs.merge.small-to-large", true);
        mobMergeCheckInterval = config.getInt("mobs.merge.check-interval", 40);
        // Passe "chunk-wide" : permet aux mobs naturels eloignes les uns des
        // autres dans un meme chunk (ou les chunks adjacents) de fusionner sans
        // dependre du seul merge-radius. Tres peu couteux : on itere uniquement
        // les UUID du chunkCache du registry.
        mobChunkWideMerge = config.getBoolean("mobs.merge.chunk-wide", true);
        mobChunkWideRadius = Math.max(0, config.getInt("mobs.merge.chunk-wide-radius", 1));
        kSpawnerDirectMobStackEnabled = config.getBoolean(
                "integrations.kspawner-mob-stack.enabled", true);

        // Hook Kenchantement / Extra-Kill : lit le NBT de l'arme du killer.
        // Si tag present -> killedCount = (fixed-kills-per-hit si > 0, sinon level+1).
        extraKillEnabled = config.getBoolean("hooks.kenchantement.extra-kill.enabled", true);
        extraKillNbtTag = config.getString("hooks.kenchantement.extra-kill.nbt-tag", "kenchant_extra_kill");
        extraKillFixed = Math.max(0, config.getInt("hooks.kenchantement.extra-kill.fixed-kills-per-hit", 0));
        
        // Loot
        mobLootPerKill = config.getBoolean("mobs.loot.per-kill", true);
        mobXpOverride = config.getInt("mobs.loot.xp-override", 0);
        
        // Blacklist mobs
        mobBlacklist = new HashSet<>();
        for (String typeName : config.getStringList("mobs.blacklist")) {
            try {
                EntityType type = EntityType.valueOf(typeName.toUpperCase());
                mobBlacklist.add(type);
            } catch (IllegalArgumentException e) {
                plugin.getLogger().warning("EntityType inconnu dans mobs.blacklist: " + typeName);
            }
        }
        
        mobIgnoreNamed = config.getBoolean("mobs.ignore-named-mobs", true);
        mobSeparateBabies = config.getBoolean("mobs.separate-babies", true);
        
        // Compare attributes
        compareSheepColor = config.getBoolean("mobs.compare-attributes.sheep-color", true);
        compareVillagerProfession = config.getBoolean("mobs.compare-attributes.villager-profession", true);
        compareSlimeSize = config.getBoolean("mobs.compare-attributes.slime-size", true);
        compareHorseVariant = config.getBoolean("mobs.compare-attributes.horse-variant", true);
        
        // === WORLDS ===
        worldsMode = config.getString("worlds.mode", "whitelist").toLowerCase();
        worldsList = new HashSet<>(config.getStringList("worlds.list"));
        
        // === REGIONS ===
        regionsEnabled = config.getBoolean("regions.enabled", true);
        disabledRegions = new HashSet<>(config.getStringList("regions.disabled-regions"));
        
        // === INTEGRATIONS ===
        clearlagProtectMobs = config.getBoolean("integrations.clearlag.protect-stacked-mobs", true);
        clearlagProtectItems = config.getBoolean("integrations.clearlag.protect-stacked-items", false);
        clearlagBlockArtificialDamage = config.getBoolean("integrations.clearlag.block-artificial-damage", true);
        mvInventoriesDelay = config.getInt("integrations.mv-inventories.world-change-delay", 3);
        creativeInventorySyncEnabled = config.getBoolean(
                "integrations.creative-inventory-sync.enabled", true);
        creativeInventoryGuardTicks = Math.max(1, config.getInt(
                "integrations.creative-inventory-sync.guard-ticks", 3));
        
        // === PERFORMANCE ===
        maxMergesPerTick = Math.max(1,
                config.getInt("performance.max-merges-per-tick", 30));
        spawnMaxItemsPerTick = Math.max(1, config.getInt(
                "performance.spawn-queue.max-items-per-tick", 96));
        spawnMaxMobsPerTick = Math.max(1, config.getInt(
                "performance.spawn-queue.max-mobs-per-tick", 48));
        spawnMaxPendingItems = Math.max(spawnMaxItemsPerTick, config.getInt(
                "performance.spawn-queue.max-pending-items", 8192));
        spawnMaxPendingMobs = Math.max(spawnMaxMobsPerTick, config.getInt(
                "performance.spawn-queue.max-pending-mobs", 4096));
        double spawnItemBudgetMs = Math.max(0.1D, config.getDouble(
                "performance.spawn-queue.item-time-budget-ms", 1.5D));
        double spawnMobBudgetMs = Math.max(0.1D, config.getDouble(
                "performance.spawn-queue.mob-time-budget-ms", 1.0D));
        spawnItemTimeBudgetNanos = Math.max(1L,
                (long) (spawnItemBudgetMs * 1_000_000.0D));
        spawnMobTimeBudgetNanos = Math.max(1L,
                (long) (spawnMobBudgetMs * 1_000_000.0D));
        mobPeriodicMaxStacksPerRun = Math.max(1, config.getInt(
                "performance.mob-periodic-merge.max-stacks-inspected-per-run", 24));
        double mobPeriodicBudgetMs = Math.max(0.1D, config.getDouble(
                "performance.mob-periodic-merge.time-budget-ms", 2.0D));
        mobPeriodicTimeBudgetNanos = Math.max(1L,
                (long) (mobPeriodicBudgetMs * 1_000_000.0D));
        directMobMaxAbsorptionsPerTick = Math.max(1, config.getInt(
                "performance.direct-mob-stack.max-absorptions-per-tick", 256));
        directMobMaxPersistedStacksPerTick = Math.max(1, config.getInt(
                "performance.direct-mob-stack.max-persisted-stacks-per-tick", 24));
        double directMobPersistenceBudgetMs = Math.max(0.1D, config.getDouble(
                "performance.direct-mob-stack.persistence-time-budget-ms", 1.0D));
        directMobPersistenceTimeBudgetNanos = Math.max(1L,
                (long) (directMobPersistenceBudgetMs * 1_000_000.0D));
        chunkRestoreMaxEntitiesPerTick = Math.max(1, config.getInt(
                "performance.chunk-restore.max-entities-per-tick", 48));
        chunkRestoreMaxChunksStartedPerTick = Math.max(1, config.getInt(
                "performance.chunk-restore.max-chunks-started-per-tick", 8));
        double chunkRestoreTimeBudgetMs = Math.max(0.1D, config.getDouble(
                "performance.chunk-restore.time-budget-ms", 2.0D));
        chunkRestoreTimeBudgetNanos = Math.max(1L,
                (long) (chunkRestoreTimeBudgetMs * 1_000_000.0D));
        // Note: merge-cooldown, async-distance-calc, chunk-batch-size sont dépréciés
        // (optimisation batch processor intégrée)
        
        if (debug) {
            plugin.getLogger().info("[Config] Chargée avec succès");
            plugin.getLogger().info("[Config] Items: " + (itemStackingEnabled ? "ON" : "OFF") + 
                ", Mobs: " + (mobStackingEnabled ? "ON" : "OFF"));
            plugin.getLogger().info("[Config] CIT names: " + citNames.size() + " entrées");
        }
    }
    
    /**
     * Traduit les codes couleur
     */
    private String color(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    private Map<String, Long> readItemStackSizes(ConfigurationSection section) {
        Map<String, Long> result = new HashMap<>();
        if (section == null) return result;
        for (String key : section.getKeys(false)) {
            long value = section.getLong(key, 0L);
            if (value <= 0L) {
                plugin.getLogger().warning(
                        "Limite ignorée dans items.custom-stack-sizes.values: " + key
                        + " (valeur attendue: entier positif)");
                continue;
            }
            result.put(StackLimitResolver.normalize(key), value);
        }
        return result;
    }

    private Map<String, Integer> readMobStackSizes(ConfigurationSection section) {
        Map<String, Integer> result = new HashMap<>();
        if (section == null) return result;
        for (String key : section.getKeys(false)) {
            int value = section.getInt(key, 0);
            String normalized = StackLimitResolver.normalize(key);
            try {
                EntityType.valueOf(normalized);
            } catch (IllegalArgumentException unknownType) {
                plugin.getLogger().warning(
                        "Créature inconnue dans mobs.custom-stack-sizes.values: " + key);
                continue;
            }
            if (value <= 0) {
                plugin.getLogger().warning(
                        "Limite ignorée dans mobs.custom-stack-sizes.values: " + key
                        + " (valeur attendue: entier positif)");
                continue;
            }
            result.put(normalized, value);
        }
        return result;
    }
    
    /**
     * Vérifie si un monde est activé pour le stacking
     */
    public boolean isWorldEnabled(String worldName) {
        if (worldsMode.equals("whitelist")) {
            return worldsList.contains(worldName);
        } else {
            return !worldsList.contains(worldName);
        }
    }
    
    /**
     * Vérifie si un material est blacklisté
     */
    public boolean isItemBlacklisted(Material material) {
        return itemBlacklist.contains(material);
    }
    
    /**
     * Vérifie si un type de mob est blacklisté
     */
    public boolean isMobBlacklisted(EntityType type) {
        return mobBlacklist.contains(type);
    }
    
    /**
     * Vérifie si une région est désactivée
     */
    public boolean isRegionDisabled(String regionId) {
        return disabledRegions.contains(regionId.toLowerCase());
    }
    
    /**
     * Obtient le nom CIT pour un ID donné
     */
    public String getCitName(String citId) {
        return citNames.get(citId);
    }
    
    /**
     * Vérifie si un tag NBT est blacklisté
     */
    public boolean isNbtBlacklisted(String tag) {
        return itemNbtBlacklist.contains(tag);
    }

    /** Cle absente, type invalide ou valeur false : fast-path desactive. */
    static boolean readDirectDropEnabled(ConfigurationSection config) {
        String path = "items.direct-drop.enabled";
        return config != null
                && config.isBoolean(path)
                && config.getBoolean(path, false);
    }

    static int sanitizeDirectDropMergeRadius(int configured) {
        return configured < -1 ? -1 : configured;
    }
    
    // === GETTERS ===

    public boolean isDebug() { return debug; }
    public int getDisplayUpdateInterval() { return displayUpdateInterval; }
    
    // Items
    public boolean isItemStackingEnabled() { return itemStackingEnabled; }
    public int getItemMergeRadius() { return itemMergeRadius; }
    public boolean isItemDirectDropEnabled() { return itemDirectDropEnabled; }
    public int getItemDirectDropMergeRadius() {
        return itemDirectDropMergeRadius < 0 ? itemMergeRadius : itemDirectDropMergeRadius;
    }
    public long getItemMaxStackSize() { return itemMaxStackSize; }
    public long getItemMaxStackSize(Material material, short data, String citId) {
        return StackLimitResolver.itemLimit(
                itemMaxStackSize,
                itemCustomStackSizesEnabled ? itemCustomStackSizes : null,
                material == null ? null : material.name(),
                data,
                citId);
    }
    public boolean hasCustomItemStackSizes() {
        return itemCustomStackSizesEnabled
                && itemCustomStackSizes != null
                && !itemCustomStackSizes.isEmpty();
    }
    public boolean isItemCustomStackSizesEnabled() {
        return itemCustomStackSizesEnabled;
    }
    public boolean isItemCustomStackSizesOnlyListed() {
        return itemCustomStackSizesEnabled && itemCustomStackSizesOnlyListed;
    }
    public boolean isItemAllowedByCustomStackSizes(Material material,
                                                   short data,
                                                   String citId) {
        return !isItemCustomStackSizesOnlyListed()
                || StackLimitResolver.hasItemLimit(
                        itemCustomStackSizes,
                        material == null ? null : material.name(),
                        data,
                        citId);
    }
    public int getCustomItemStackSizeCount() {
        return itemCustomStackSizes == null ? 0 : itemCustomStackSizes.size();
    }
    public String getItemDisplayFormat() { return itemDisplayFormat; }
    public boolean isAutoBlacklistDurability() { return autoBlacklistDurability; }
    public boolean isAutoBlacklistEnchanted() { return autoBlacklistEnchanted; }
    public boolean isAutoBlacklistCustomMeta() { return autoBlacklistCustomMeta; }
    public Set<Material> getItemBlacklist() { return itemBlacklist; }
    public Set<String> getItemNbtBlacklist() { return itemNbtBlacklist; }
    public boolean isCitEnabled() { return citEnabled; }
    public String getCitNbtTag() { return citNbtTag; }
    public Map<String, String> getCitNames() { return citNames; }
    
    /**
     * Obtient le nom personnalisé d'un bloc par son Material:Data
     * @param material Le material du bloc
     * @param data La data value (durability) du bloc
     * @return Le nom personnalisé ou null si non configuré
     */
    public String getCustomBlockName(Material material, short data) {
        // D'abord essayer avec la data value
        String key = material.name() + ":" + data;
        String name = customBlockNames.get(key);
        if (name != null) return name;
        
        // Sinon essayer sans data value (data = 0 implicite)
        return customBlockNames.get(material.name());
    }
    
    public Map<String, String> getCustomBlockNames() { return customBlockNames; }
    
    // Mobs
    public boolean isMobStackingEnabled() { return mobStackingEnabled; }
    public int getMobMergeRadius() { return mobMergeRadius; }
    public int getMobMaxStackSize() { return mobMaxStackSize; }
    public int getMobMaxStackSize(EntityType type) {
        return StackLimitResolver.mobLimit(
                mobMaxStackSize,
                mobCustomStackSizesEnabled ? mobCustomStackSizes : null,
                type == null ? null : type.name());
    }
    public boolean isMobCustomStackSizesEnabled() {
        return mobCustomStackSizesEnabled;
    }
    public boolean isMobCustomStackSizesOnlyListed() {
        return mobCustomStackSizesEnabled && mobCustomStackSizesOnlyListed;
    }
    public boolean isMobAllowedByCustomStackSizes(EntityType type) {
        return !isMobCustomStackSizesOnlyListed()
                || StackLimitResolver.hasMobLimit(
                        mobCustomStackSizes,
                        type == null ? null : type.name());
    }
    public int getCustomMobStackSizeCount() {
        return mobCustomStackSizes == null ? 0 : mobCustomStackSizes.size();
    }
    public String getMobDisplayFormat() { return mobDisplayFormat; }
    public boolean isMobDisableAI() { return mobDisableAI; }
    public boolean isMobKeepRepresentativePosition() {
        return mobKeepRepresentativePosition;
    }
    public int getMobRepresentativeAnchorTicks() { return mobRepresentativeAnchorTicks; }
    public boolean isMobHideGhostEffects() { return mobHideGhostEffects; }
    public boolean isMobSmallToLarge() { return mobSmallToLarge; }
    public int getMobMergeCheckInterval() { return mobMergeCheckInterval; }
    public boolean isMobLootPerKill() { return mobLootPerKill; }
    public int getMobXpOverride() { return mobXpOverride; }
    public Set<EntityType> getMobBlacklist() { return mobBlacklist; }
    public boolean isMobIgnoreNamed() { return mobIgnoreNamed; }
    public boolean isMobSeparateBabies() { return mobSeparateBabies; }
    public boolean isCompareSheepColor() { return compareSheepColor; }
    public boolean isCompareVillagerProfession() { return compareVillagerProfession; }
    public boolean isCompareSlimeSize() { return compareSlimeSize; }
    public boolean isCompareHorseVariant() { return compareHorseVariant; }
    
    // Worlds
    public String getWorldsMode() { return worldsMode; }
    public Set<String> getWorldsList() { return worldsList; }
    
    // Regions
    public boolean isRegionsEnabled() { return regionsEnabled; }
    public Set<String> getDisabledRegions() { return disabledRegions; }
    
    // Integrations
    public boolean isClearlagProtectMobs() { return clearlagProtectMobs; }
    public boolean isClearlagProtectItems() { return clearlagProtectItems; }
    public boolean isClearlagBlockArtificialDamage() { return clearlagBlockArtificialDamage; }
    public int getMvInventoriesDelay() { return mvInventoriesDelay; }
    public boolean isCreativeInventorySyncEnabled() {
        return creativeInventorySyncEnabled;
    }
    public int getCreativeInventoryGuardTicks() {
        return creativeInventoryGuardTicks;
    }
    
    // Performance
    public int getMaxMergesPerTick() { return maxMergesPerTick; }
    public int getSpawnMaxItemsPerTick() { return spawnMaxItemsPerTick; }
    public int getSpawnMaxMobsPerTick() { return spawnMaxMobsPerTick; }
    public int getSpawnMaxPendingItems() { return spawnMaxPendingItems; }
    public int getSpawnMaxPendingMobs() { return spawnMaxPendingMobs; }
    public long getSpawnItemTimeBudgetNanos() { return spawnItemTimeBudgetNanos; }
    public long getSpawnMobTimeBudgetNanos() { return spawnMobTimeBudgetNanos; }
    public int getChunkRestoreMaxEntitiesPerTick() {
        return chunkRestoreMaxEntitiesPerTick;
    }
    public int getChunkRestoreMaxChunksStartedPerTick() {
        return chunkRestoreMaxChunksStartedPerTick;
    }
    public long getChunkRestoreTimeBudgetNanos() {
        return chunkRestoreTimeBudgetNanos;
    }
    public boolean isMobChunkWideMerge() { return mobChunkWideMerge; }
    public int getMobChunkWideRadius() { return mobChunkWideRadius; }
    public boolean isKSpawnerDirectMobStackEnabled() { return kSpawnerDirectMobStackEnabled; }

    public int getMobPeriodicMaxStacksPerRun() { return mobPeriodicMaxStacksPerRun; }
    public long getMobPeriodicTimeBudgetNanos() { return mobPeriodicTimeBudgetNanos; }
    public int getDirectMobMaxAbsorptionsPerTick() { return directMobMaxAbsorptionsPerTick; }
    public int getDirectMobMaxPersistedStacksPerTick() { return directMobMaxPersistedStacksPerTick; }
    public long getDirectMobPersistenceTimeBudgetNanos() {
        return directMobPersistenceTimeBudgetNanos;
    }

    // Hook Kenchantement / Extra-Kill
    public boolean isExtraKillEnabled() { return extraKillEnabled; }
    public String getExtraKillNbtTag() { return extraKillNbtTag; }
    public int getExtraKillFixed() { return extraKillFixed; }
    
    // Extra aliases for compatibility
    public boolean isDebugMode() { return debug; }
    public void setDebugMode(boolean value) { this.debug = value; }
    public void reload() { load(); }
    public boolean isRegionBlacklisted(String regionId) { return isRegionDisabled(regionId); }
    public boolean isMvInventoriesProtection() { return mvInventoriesDelay > 0; }
}
