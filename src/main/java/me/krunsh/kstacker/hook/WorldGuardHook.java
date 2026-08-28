package me.krunsh.kstacker.hook;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Bukkit;
import org.bukkit.Location;

import me.krunsh.kstacker.KStacker;

/**
 * Hook pour WorldGuard
 * Vérifie si le stacking est autorisé dans une région
 * 
 * OPTIMISATION: Cache par chunk pour éviter la reflection à chaque vérification
 */
public class WorldGuardHook {

    private final KStacker plugin;
    private boolean enabled = false;
    
    // Références reflection
    private Object worldGuardPlugin;
    private Method getRegionManagerMethod;
    private Method getApplicableRegionsMethod;
    
    // === CACHE OPTIMISATION ===
    // Cache exact par monde et bloc. Une région WorldGuard peut ne couvrir
    // qu'une partie d'un chunk ou une plage verticale : un cache par chunk
    // pourrait donc autoriser une fusion à un emplacement interdit.
    private final Map<UUID, ConcurrentHashMap<Long, CacheEntry>> regionCache =
            new ConcurrentHashMap<>();
    
    // Durée du cache en millisecondes (5 secondes)
    private static final long CACHE_DURATION_MS = 5000L;
    
    // Nettoyage du cache tous les X accès
    private int accessCount = 0;
    private static final int CLEANUP_THRESHOLD = 100;
    
    private static class CacheEntry {
        final boolean allowed;
        final long timestamp;
        
        CacheEntry(boolean allowed) {
            this.allowed = allowed;
            this.timestamp = System.currentTimeMillis();
        }
        
        boolean isExpired() {
            return System.currentTimeMillis() - timestamp > CACHE_DURATION_MS;
        }
    }

    public WorldGuardHook(KStacker plugin) {
        this.plugin = plugin;
    }

    /**
     * Tente d'initialiser le hook WorldGuard
     */
    public boolean init() {
        // Vérifier si WorldGuard est présent
        if (!Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            plugin.getLogger().info("[WorldGuard] Plugin non détecté");
            return false;
        }
        
        try {
            // WorldGuard 6.x (1.8)
            Class<?> wgClass = Class.forName("com.sk89q.worldguard.bukkit.WorldGuardPlugin");
            Method getInstanceMethod = wgClass.getMethod("inst");
            worldGuardPlugin = getInstanceMethod.invoke(null);
            
            // Méthode pour obtenir le RegionManager d'un monde
            getRegionManagerMethod = wgClass.getMethod("getRegionManager", org.bukkit.World.class);
            
            // Méthode pour obtenir les régions à une position
            Class<?> regionManagerClass = Class.forName("com.sk89q.worldguard.protection.managers.RegionManager");
            
            // En 1.8/WG6, c'est getApplicableRegions(Vector)
            try {
                Class<?> vectorClassOld = Class.forName("com.sk89q.worldedit.Vector");
                getApplicableRegionsMethod = regionManagerClass.getMethod("getApplicableRegions", vectorClassOld);
            } catch (ClassNotFoundException e) {
                // Fallback pour différentes versions
                getApplicableRegionsMethod = regionManagerClass.getMethod("getApplicableRegions", 
                    Class.forName("com.sk89q.worldedit.math.BlockVector3"));
            }
            
            enabled = true;
            plugin.getLogger().info("[WorldGuard] Hook activé");
            return true;
            
        } catch (ClassNotFoundException e) {
            plugin.debug("[WorldGuard] Classe non trouvée: " + e.getMessage());
            return false;
        } catch (NoSuchMethodException e) {
            plugin.debug("[WorldGuard] Méthode non trouvée: " + e.getMessage());
            return false;
        } catch (Exception e) {
            plugin.getLogger().warning("[WorldGuard] Erreur d'initialisation: " + e.getMessage());
            return false;
        }
    }

    /**
     * Vérifie si le stacking est autorisé à cette position
     * Retourne false si la région est blacklistée
     * 
     * OPTIMISATION: Utilise un cache par chunk pour éviter la reflection répétée
     */
    public boolean isStackingAllowed(Location location) {
        if (!enabled) {
            return true;
        }
        
        // Cleanup périodique du cache
        maybeCacheCleanup();
        
        UUID worldId = location.getWorld().getUID();
        ConcurrentHashMap<Long, CacheEntry> worldCache = regionCache.computeIfAbsent(
                worldId, ignored -> new ConcurrentHashMap<Long, CacheEntry>());
        long blockKey = SpatialBlockKey.pack(
                location.getBlockX(), location.getBlockY(), location.getBlockZ());
        
        // Vérifier le cache
        CacheEntry cached = worldCache.get(blockKey);
        if (cached != null && !cached.isExpired()) {
            return cached.allowed;
        }
        
        // Pas dans le cache ou expiré - faire la vérification réelle
        boolean allowed = checkRegionAllowed(location);
        
        // Mettre en cache
        worldCache.put(blockKey, new CacheEntry(allowed));
        
        return allowed;
    }
    
    /**
     * Vérifie réellement si la région autorise le stacking (avec reflection)
     */
    private boolean checkRegionAllowed(Location location) {
        try {
            // Obtenir le RegionManager pour ce monde
            Object regionManager = getRegionManagerMethod.invoke(worldGuardPlugin, location.getWorld());
            
            if (regionManager == null) {
                return true;
            }
            
            // Créer le Vector pour la position
            Object vector = createVector(location);
            
            if (vector == null) {
                return true;
            }
            
            // Obtenir les régions applicables
            Object applicableRegions = getApplicableRegionsMethod.invoke(regionManager, vector);
            
            // Parcourir les régions
            Method getRegionsMethod = applicableRegions.getClass().getMethod("getRegions");
            Iterable<?> regions = (Iterable<?>) getRegionsMethod.invoke(applicableRegions);
            
            for (Object region : regions) {
                Method getIdMethod = region.getClass().getMethod("getId");
                String regionId = (String) getIdMethod.invoke(region);
                
                // Vérifier si la région est blacklistée
                if (plugin.getConfigManager().isRegionBlacklisted(regionId)) {
                    return false;
                }
            }
            
            return true;
            
        } catch (Exception e) {
            plugin.debug("[WorldGuard] Erreur vérification région: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * Nettoie le cache périodiquement
     */
    private void maybeCacheCleanup() {
        accessCount++;
        if (accessCount >= CLEANUP_THRESHOLD) {
            accessCount = 0;
            for (Map.Entry<UUID, ConcurrentHashMap<Long, CacheEntry>> entry
                    : regionCache.entrySet()) {
                ConcurrentHashMap<Long, CacheEntry> worldCache = entry.getValue();
                worldCache.entrySet().removeIf(e -> e.getValue().isExpired());
                if (worldCache.isEmpty()) {
                    regionCache.remove(entry.getKey(), worldCache);
                }
            }
        }
    }
    
    /**
     * Vide le cache (appelé lors d'un reload)
     */
    public void clearCache() {
        regionCache.clear();
    }

    /**
     * Crée un Vector WorldEdit à partir d'une Location
     */
    private Object createVector(Location location) {
        try {
            // WorldEdit 5.x / WorldGuard 6.x
            Class<?> vectorClass = Class.forName("com.sk89q.worldedit.Vector");
            return vectorClass.getConstructor(double.class, double.class, double.class)
                .newInstance(location.getX(), location.getY(), location.getZ());
        } catch (ClassNotFoundException e) {
            // WorldEdit 7.x
            try {
                Class<?> vectorClass = Class.forName("com.sk89q.worldedit.math.BlockVector3");
                Method atMethod = vectorClass.getMethod("at", int.class, int.class, int.class);
                return atMethod.invoke(null, location.getBlockX(), location.getBlockY(), location.getBlockZ());
            } catch (Exception ex) {
                return null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Vérifie si le hook est activé
     */
    public boolean isEnabled() {
        return enabled;
    }
}
