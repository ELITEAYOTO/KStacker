package me.krunsh.kstacker;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Entity;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

import me.krunsh.kstacker.command.KStackerCommand;
import me.krunsh.kstacker.api.StackKillResult;
import me.krunsh.kstacker.config.ConfigManager;
import me.krunsh.kstacker.hook.ClearlagHook;
import me.krunsh.kstacker.hook.KHopeDirectDropBridge;
import me.krunsh.kstacker.hook.WorldGuardHook;
import me.krunsh.kstacker.item.ItemStackService;
import me.krunsh.kstacker.item.RawSimpleItemInspector;
import me.krunsh.kstacker.listener.ChunkListener;
import me.krunsh.kstacker.listener.CreeperStateListener;
import me.krunsh.kstacker.listener.CreativeInventorySyncGuard;
import me.krunsh.kstacker.listener.ItemPickupListener;
import me.krunsh.kstacker.listener.ItemMergeListener;
import me.krunsh.kstacker.listener.ItemSpawnListener;
import me.krunsh.kstacker.listener.MobDamageListener;
import me.krunsh.kstacker.listener.MobDeathListener;
import me.krunsh.kstacker.listener.MobLethalDamageListener;
import me.krunsh.kstacker.listener.MobSpawnListener;
import me.krunsh.kstacker.listener.WorldChangeListener;
import me.krunsh.kstacker.mob.MobStackService;
import me.krunsh.kstacker.nms.NMSHandler;
import me.krunsh.kstacker.nms.NMSHandler_v1_8_R3;
import me.krunsh.kstacker.registry.StackedItemRegistry;
import me.krunsh.kstacker.registry.StackedMobRegistry;
import me.krunsh.kstacker.task.SpawnBatchProcessor;
import me.krunsh.kstacker.task.ChunkRestoreProcessor;

/**
 * KStacker - Plugin de stacking avancé pour items et mobs
 * Optimisé pour Spigot/Paper 1.8.8 - Serveur Faction/PvP
 * 
 * @author Krunsh
 */
public class KStacker extends JavaPlugin {

    private static KStacker instance;
    
    // Managers
    private ConfigManager configManager;
    private NMSHandler nmsHandler;
    
    // Registries
    private StackedItemRegistry itemRegistry;
    private StackedMobRegistry mobRegistry;
    
    // Services
    private ItemStackService itemStackService;
    private RawSimpleItemInspector rawSimpleItemInspector;
    private MobStackService mobStackService;
    
    // Hooks
    private WorldGuardHook worldGuardHook;
    private ClearlagHook clearlagHook;
    private KHopeDirectDropBridge kHopeDirectDropBridge;
    
    // Tasks
    private SpawnBatchProcessor spawnBatchProcessor;
    private ChunkRestoreProcessor chunkRestoreProcessor;
    private CreativeInventorySyncGuard creativeInventorySyncGuard;
    private int mobMergeTicks;
    
    // Listener pour protection MvInventories
    private WorldChangeListener worldChangeListener;
    
    @Override
    public void onEnable() {
        instance = this;
        long startTime = System.currentTimeMillis();
        
        // 1. Charger la configuration
        configManager = new ConfigManager(this);
        configManager.load();
        
        // 2. Initialiser le handler NMS (pour désactivation IA)
        nmsHandler = new NMSHandler_v1_8_R3(this);
        if (!nmsHandler.isSupported()) {
            getLogger().warning("Version NMS non supportée - Désactivation IA des mobs indisponible");
        }

        // Inspecteur zero-copy du direct-drop. Une incompatibilite conserve
        // automatiquement le chemin EntityItem normal.
        rawSimpleItemInspector = RawSimpleItemInspector.initialize(this);
        if (rawSimpleItemInspector.isAvailable()) {
            debug("[Items] Inspecteur NMS direct-drop: actif");
        }
        
        // 3. Initialiser les registries
        itemRegistry = new StackedItemRegistry(this);
        mobRegistry = new StackedMobRegistry(this);
        
        // 4. Initialiser les services
        itemStackService = new ItemStackService(this);
        mobStackService = new MobStackService(this);

        // Services de travail borné. Ils existent avant l'enregistrement des
        // listeners afin qu'aucun événement de chargement ne voie un getter nul.
        spawnBatchProcessor = new SpawnBatchProcessor(this);
        chunkRestoreProcessor = new ChunkRestoreProcessor(this);
        creativeInventorySyncGuard = new CreativeInventorySyncGuard(this);

        // 5. Initialiser les hooks (optionnels)
        initHooks();

        // KHopeSpigot direct-drop bridge. Registration is optional and safe:
        // when unavailable, server producers retain their vanilla fallback.
        // WorldGuard is now fully initialized before this bridge becomes live.
        kHopeDirectDropBridge = new KHopeDirectDropBridge(this);
        kHopeDirectDropBridge.register();
        
        // 6. Enregistrer les listeners
        registerListeners();
        
        // 7. Enregistrer les commandes
        getCommand("kstacker").setExecutor(new KStackerCommand(this));
        
        // 8. Démarrer les tâches périodiques
        startTasks();
        
        long elapsed = System.currentTimeMillis() - startTime;
        logPremiumStartup(elapsed);
        logStats();
    }

    @Override
    public void onDisable() {
        int itemStacks = itemRegistry == null ? 0 : itemRegistry.size();
        int mobStacks = mobRegistry == null ? 0 : mobRegistry.size();
        int flushedMobCounters = mobStackService == null
                ? 0 : mobStackService.flushAllPendingDirectPersistence();

        // Release the server-held MethodHandle before plugin teardown/reload.
        if (kHopeDirectDropBridge != null) {
            kHopeDirectDropBridge.unregister();
        }

        // Vider le batch processor
        if (spawnBatchProcessor != null) {
            spawnBatchProcessor.clear();
        }
        if (chunkRestoreProcessor != null) {
            chunkRestoreProcessor.clear();
        }
        if (creativeInventorySyncGuard != null) {
            creativeInventorySyncGuard.clear();
        }
        
        // Sauvegarder les registries
        if (itemRegistry != null) {
            itemRegistry.saveAll();
        }
        if (mobRegistry != null) {
            mobRegistry.saveAll();
        }
        
        console("&8[&6KStacker&8] &cARRÊT &8• &7stacks &f"
                + itemStacks + " items / " + mobStacks + " mobs"
                + " &8• &7NBT finalisés &f" + flushedMobCounters);
        instance = null;
    }
    
    /**
     * Initialise les hooks avec les plugins externes
     */
    private void initHooks() {
        // WorldGuard
        if (Bukkit.getPluginManager().getPlugin("WorldGuard") != null) {
            worldGuardHook = new WorldGuardHook(this);
            if (worldGuardHook.init()) {
                debug("[Hook] WorldGuard: activé");
            }
        } else {
            worldGuardHook = new WorldGuardHook(this);
        }
        
        // ClearLag
        if (Bukkit.getPluginManager().getPlugin("ClearLag") != null) {
            clearlagHook = new ClearlagHook(this);
            if (clearlagHook.init()) {
                debug("[Hook] ClearLag: activé - Mobs stackés protégés");
            }
        }
    }
    
    /**
     * Enregistre tous les listeners
     */
    private void registerListeners() {
        // Protection MvInventories - doit être créé en premier
        worldChangeListener = new WorldChangeListener(this);
        Bukkit.getPluginManager().registerEvents(worldChangeListener, this);
        Bukkit.getPluginManager().registerEvents(creativeInventorySyncGuard, this);
        
        // Toujours enregistrés : le reload peut activer/désactiver la création
        // de nouveaux stacks. Les stacks déjà persistés restent gérés afin de
        // ne jamais perdre leur quantité logique pendant une désactivation.
        Bukkit.getPluginManager().registerEvents(new ItemSpawnListener(this), this);
        Bukkit.getPluginManager().registerEvents(new ItemMergeListener(this), this);
        Bukkit.getPluginManager().registerEvents(new ItemPickupListener(this), this);
        Bukkit.getPluginManager().registerEvents(
                new me.krunsh.kstacker.listener.HopperPickupListener(this), this);
        
        Bukkit.getPluginManager().registerEvents(new CreeperStateListener(this), this);
        Bukkit.getPluginManager().registerEvents(new MobSpawnListener(this), this);
        Bukkit.getPluginManager().registerEvents(new MobDamageListener(this), this);
        Bukkit.getPluginManager().registerEvents(new MobLethalDamageListener(this), this);
        Bukkit.getPluginManager().registerEvents(new MobDeathListener(this), this);
        
        // Chunks (load/unload)
        Bukkit.getPluginManager().registerEvents(new ChunkListener(this), this);
    }
    
    /**
     * Démarre les tâches périodiques
     */
    private void startTasks() {
        // OPTIMISATION: Batch processor pour les spawns (1 tick delay)
        Bukkit.getScheduler().runTaskTimer(this, spawnBatchProcessor, 1L, 1L);

        // Restauration progressive des NBT de chunks, strictement bornée.
        Bukkit.getScheduler().runTaskTimer(this, chunkRestoreProcessor, 1L, 1L);
        int initiallyQueuedChunks = chunkRestoreProcessor.queueAlreadyLoadedChunks();
        if (initiallyQueuedChunks > 0) {
            debug("[Chunks] Restauration progressive planifiée pour "
                    + initiallyQueuedChunks + " chunks déjà chargés");
        }

        // Fenêtre vide presque tout le temps; resynchronise seulement les
        // joueurs créatifs venant de ramasser un stack KStacker.
        Bukkit.getScheduler().runTaskTimer(this, creativeInventorySyncGuard, 1L, 1L);
        
        // Tâche de merge mob périodique (léger)
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            int interval = Math.max(1, configManager.getMobMergeCheckInterval());
            if (++mobMergeTicks >= interval) {
                mobMergeTicks = 0;
                mobStackService.runPeriodicMerge();
            }
        }, 1L, 1L);
        
        // Tâche de nettoyage du registry (entités mortes)
        // OPTIMISATION: Intervalle augmenté car le cleanup est maintenant lazy
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            itemRegistry.cleanup();
            mobRegistry.cleanup();
        }, 1200L, 1200L); // Toutes les 60 secondes (au lieu de 30)
    }
    
    /**
     * Log les statistiques de démarrage
     */
    private void logStats() {
        if (configManager.isDebug()) {
            getLogger().info("[Debug] Auto-blacklist durabilité: " + configManager.isAutoBlacklistDurability());
            getLogger().info("[Debug] Auto-blacklist enchantements: " + configManager.isAutoBlacklistEnchanted());
            getLogger().info("[Debug] Mondes configurés: " + configManager.getWorldsList().size());
        }
    }

    private void logPremiumStartup(long elapsedMs) {
        String itemPolicy = configManager.isItemCustomStackSizesOnlyListed()
                ? "liste " + configManager.getCustomItemStackSizeCount()
                : (configManager.isItemCustomStackSizesEnabled()
                        ? "global + " + configManager.getCustomItemStackSizeCount() + " custom"
                        : "global");
        String mobPolicy = configManager.isMobCustomStackSizesOnlyListed()
                ? "liste " + configManager.getCustomMobStackSizeCount()
                : (configManager.isMobCustomStackSizesEnabled()
                        ? "global + " + configManager.getCustomMobStackSizeCount() + " custom"
                        : "global");
        String hooks = (worldGuardHook != null && worldGuardHook.isEnabled()
                ? "WorldGuard " : "")
                + (clearlagHook != null && clearlagHook.isEnabled()
                        ? "ClearLag " : "")
                + (kHopeDirectDropBridge != null && kHopeDirectDropBridge.isRegistered()
                        ? "KHopeDirectDrop" : "");
        if (hooks.trim().isEmpty()) hooks = "aucun";

        console("&8[&6KStacker&8] &6◆ &fKStacker &7v" + getDescription().getVersion()
                + " &8• &aPRÊT &8• &7" + elapsedMs + " ms");
        console("&8[&6KStacker&8] &7Items &f" + state(configManager.isItemStackingEnabled())
                + " &8(" + itemPolicy + ") &8• &7Mobs &f"
                + state(configManager.isMobStackingEnabled()) + " &8(" + mobPolicy + ")");
        console("&8[&6KStacker&8] &7Hooks &f" + hooks.trim()
                + " &8• &7NMS &f" + (nmsHandler.isSupported() ? "v1_8_R3" : "indisponible"));
    }

    private String state(boolean enabled) {
        return enabled ? ChatColor.GREEN + "ON" + ChatColor.WHITE
                : ChatColor.RED + "OFF" + ChatColor.WHITE;
    }

    private void console(String message) {
        Bukkit.getConsoleSender().sendMessage(
                ChatColor.translateAlternateColorCodes('&', message));
    }
    
    /**
     * Recharge la configuration
     */
    public void reload() {
        if (kHopeDirectDropBridge != null) {
            kHopeDirectDropBridge.unregister();
        }
        configManager.load();
        mobMergeTicks = 0;
        if (spawnBatchProcessor != null) {
            spawnBatchProcessor.updateLimits();
        }
        if (kHopeDirectDropBridge != null) {
            kHopeDirectDropBridge.register();
        }
        getLogger().info("Configuration rechargée");
    }
    
    // === GETTERS ===
    
    public static KStacker getInstance() {
        return instance;
    }
    
    public ConfigManager getConfigManager() {
        return configManager;
    }
    
    public NMSHandler getNmsHandler() {
        return nmsHandler;
    }
    
    public StackedItemRegistry getItemRegistry() {
        return itemRegistry;
    }
    
    public StackedMobRegistry getMobRegistry() {
        return mobRegistry;
    }
    
    public ItemStackService getItemStackService() {
        return itemStackService;
    }

    public RawSimpleItemInspector getRawSimpleItemInspector() {
        return rawSimpleItemInspector;
    }
    
    public MobStackService getMobStackService() {
        return mobStackService;
    }

    /** Point d'entrée stable découvert par KSpawner sans liaison de classloader. */
    public boolean tryAbsorbKSpawnerSpawn(org.bukkit.entity.LivingEntity prototype, int amount) {
        return mobStackService != null
                && mobStackService.tryAbsorbKSpawnerSpawn(prototype, amount);
    }
    
    public WorldGuardHook getWorldGuardHook() {
        return worldGuardHook;
    }
    
    public ClearlagHook getClearlagHook() {
        return clearlagHook;
    }

    public KHopeDirectDropBridge getKHopeDirectDropBridge() {
        return kHopeDirectDropBridge;
    }
    
    public WorldChangeListener getWorldChangeListener() {
        return worldChangeListener;
    }
    
    public SpawnBatchProcessor getSpawnBatchProcessor() {
        return spawnBatchProcessor;
    }

    public ChunkRestoreProcessor getChunkRestoreProcessor() {
        return chunkRestoreProcessor;
    }

    public CreativeInventorySyncGuard getCreativeInventorySyncGuard() {
        return creativeInventorySyncGuard;
    }

    /**
     * Lit exclusivement les metadata dont ce plugin est propriétaire.
     * Une clé homonyme posée par un autre plugin ne peut donc pas multiplier
     * les récompenses d'un consommateur de l'API.
     */
    public StackKillResult getStackKillResult(Entity entity) {
        if (entity == null) {
            return StackKillResult.evaluate(false, null, null);
        }
        boolean ownedGhost = ownedMetadata(entity,
                MobStackService.META_GHOST) != null;
        MetadataValue multiplier = ownedMetadata(entity,
                MobStackService.META_KILL_MULTIPLIER);
        MetadataValue origin = ownedMetadata(entity,
                MobStackService.META_ORIGIN_STACK_ID);
        return StackKillResult.evaluate(ownedGhost,
                multiplier == null ? null : Integer.valueOf(multiplier.asInt()),
                origin == null ? null : origin.asString());
    }

    private MetadataValue ownedMetadata(Entity entity, String key) {
        for (MetadataValue value : entity.getMetadata(key)) {
            if (value != null && value.getOwningPlugin() == this) {
                return value;
            }
        }
        return null;
    }
    
    /**
     * Vérifie si le stacking est autorisé pour cette location
     */
    public boolean isStackingAllowed(org.bukkit.Location location) {
        // Vérifier le monde
        if (!configManager.isWorldEnabled(location.getWorld().getName())) {
            return false;
        }
        
        // Vérifier WorldGuard
        if (worldGuardHook != null && worldGuardHook.isEnabled()) {
            if (!worldGuardHook.isStackingAllowed(location)) {
                return false;
            }
        }
        
        return true;
    }
    
    /**
     * Log de debug
     */
    public void debug(String message) {
        if (configManager.isDebug()) {
            getLogger().info("[Debug] " + message);
        }
    }
}
