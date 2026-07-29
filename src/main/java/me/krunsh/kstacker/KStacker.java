package me.krunsh.kstacker;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.java.JavaPlugin;

import me.krunsh.kstacker.command.KStackerCommand;
import me.krunsh.kstacker.api.StackKillResult;
import me.krunsh.kstacker.config.ConfigManager;
import me.krunsh.kstacker.hook.ClearlagHook;
import me.krunsh.kstacker.hook.WorldGuardHook;
import me.krunsh.kstacker.item.ItemStackService;
import me.krunsh.kstacker.listener.ChunkListener;
import me.krunsh.kstacker.listener.CreeperStateListener;
import me.krunsh.kstacker.listener.ItemPickupListener;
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
    private MobStackService mobStackService;
    
    // Hooks
    private WorldGuardHook worldGuardHook;
    private ClearlagHook clearlagHook;
    
    // Tasks
    private SpawnBatchProcessor spawnBatchProcessor;
    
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
        
        // 3. Initialiser les registries
        itemRegistry = new StackedItemRegistry(this);
        mobRegistry = new StackedMobRegistry(this);
        
        // 4. Initialiser les services
        itemStackService = new ItemStackService(this);
        mobStackService = new MobStackService(this);
        
        // 5. Initialiser les hooks (optionnels)
        initHooks();
        
        // 6. Enregistrer les listeners
        registerListeners();
        
        // 7. Enregistrer les commandes
        getCommand("kstacker").setExecutor(new KStackerCommand(this));
        
        // 8. Démarrer les tâches périodiques
        startTasks();
        
        long elapsed = System.currentTimeMillis() - startTime;
        getLogger().info("KStacker v" + getDescription().getVersion() + " activé en " + elapsed + "ms");
        logStats();
    }

    @Override
    public void onDisable() {
        // Vider le batch processor
        if (spawnBatchProcessor != null) {
            spawnBatchProcessor.clear();
        }
        
        // Sauvegarder les registries
        if (itemRegistry != null) {
            itemRegistry.saveAll();
        }
        if (mobRegistry != null) {
            mobRegistry.saveAll();
        }
        
        getLogger().info("KStacker désactivé");
    }
    
    /**
     * Initialise les hooks avec les plugins externes
     */
    private void initHooks() {
        // WorldGuard
        if (Bukkit.getPluginManager().getPlugin("WorldGuard") != null) {
            worldGuardHook = new WorldGuardHook(this);
            if (worldGuardHook.init()) {
                getLogger().info("[Hook] WorldGuard: activé");
            }
        } else {
            worldGuardHook = new WorldGuardHook(this);
        }
        
        // ClearLag
        if (Bukkit.getPluginManager().getPlugin("ClearLag") != null) {
            clearlagHook = new ClearlagHook(this);
            if (clearlagHook.init()) {
                getLogger().info("[Hook] ClearLag: activé - Mobs stackés protégés");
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
        
        // Items
        if (configManager.isItemStackingEnabled()) {
            Bukkit.getPluginManager().registerEvents(new ItemSpawnListener(this), this);
            Bukkit.getPluginManager().registerEvents(new ItemPickupListener(this), this);
            Bukkit.getPluginManager().registerEvents(
                    new me.krunsh.kstacker.listener.HopperPickupListener(this), this);
            getLogger().info("[Items] Stacking activé (rayon: " + configManager.getItemMergeRadius() + " blocs)");
        }
        
        // Mobs
        if (configManager.isMobStackingEnabled()) {
            Bukkit.getPluginManager().registerEvents(new CreeperStateListener(this), this);
            Bukkit.getPluginManager().registerEvents(new MobSpawnListener(this), this);
            Bukkit.getPluginManager().registerEvents(new MobDamageListener(this), this);
            Bukkit.getPluginManager().registerEvents(new MobLethalDamageListener(this), this);
            Bukkit.getPluginManager().registerEvents(new MobDeathListener(this), this);
            getLogger().info("[Mobs] Stacking activé (rayon: " + configManager.getMobMergeRadius() + " blocs, max: " + configManager.getMobMaxStackSize() + ")");
        }
        
        // Chunks (load/unload)
        Bukkit.getPluginManager().registerEvents(new ChunkListener(this), this);
    }
    
    /**
     * Démarre les tâches périodiques
     */
    private void startTasks() {
        // OPTIMISATION: Batch processor pour les spawns (1 tick delay)
        spawnBatchProcessor = new SpawnBatchProcessor(this);
        Bukkit.getScheduler().runTaskTimer(this, spawnBatchProcessor, 1L, 1L);
        
        // Tâche de merge mob périodique (léger)
        if (configManager.isMobStackingEnabled()) {
            int interval = configManager.getMobMergeCheckInterval();
            Bukkit.getScheduler().runTaskTimer(this, () -> {
                mobStackService.runPeriodicMerge();
            }, interval, interval);
        }
        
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
    
    /**
     * Recharge la configuration
     */
    public void reload() {
        configManager.load();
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
    
    public MobStackService getMobStackService() {
        return mobStackService;
    }
    
    public WorldGuardHook getWorldGuardHook() {
        return worldGuardHook;
    }
    
    public ClearlagHook getClearlagHook() {
        return clearlagHook;
    }
    
    public WorldChangeListener getWorldChangeListener() {
        return worldChangeListener;
    }
    
    public SpawnBatchProcessor getSpawnBatchProcessor() {
        return spawnBatchProcessor;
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
