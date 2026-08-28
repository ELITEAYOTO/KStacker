package me.krunsh.kstacker.registry;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Chunk;
import org.bukkit.entity.LivingEntity;

import me.krunsh.kstacker.KStacker;

/**
 * Registry des mobs stackés
 * Stocke le compteur de stack de chaque mob
 * Thread-safe avec ConcurrentHashMap
 * 
 * OPTIMISATION: Utilise WeakReference pour cleanup O(1)
 * et cache par chunk pour le merge périodique efficace.
 */
public class StackedMobRegistry {

    private final KStacker plugin;
    
    /**
     * Données d'un mob stacké avec référence faible à l'entité
     */
    private static class StackedMobData {
        final WeakReference<LivingEntity> entityRef;
        int count;
        long chunkKey; // Cache de la position chunk pour grouper
        
        StackedMobData(LivingEntity entity, int count) {
            this.entityRef = new WeakReference<>(entity);
            this.count = count;
            this.chunkKey = getChunkKey(entity);
        }
        
        boolean isValid() {
            LivingEntity mob = entityRef.get();
            return mob != null && mob.isValid() && !mob.isDead();
        }
        
        LivingEntity getEntity() {
            return entityRef.get();
        }
        
        private static long getChunkKey(LivingEntity entity) {
            return StackedMobRegistry.getChunkKey(entity.getLocation().getChunk());
        }
    }
    
    // Map UUID -> données du stack
    private final Map<UUID, StackedMobData> stackedMobs = new ConcurrentHashMap<>();
    
    // Cache par chunk pour le merge efficace (chunk key -> Set d'UUIDs)
    private final Map<Long, Set<UUID>> chunkCache = new ConcurrentHashMap<>();

    // File circulaire persistante pour la fusion périodique. Elle évite de
    // recréer une liste de tous les stacks à chaque passage.
    private final Deque<UUID> periodicQueue = new ArrayDeque<>();
    private final Set<UUID> periodicQueued = new HashSet<>();
    
    // Statistiques
    private long totalMobsStacked = 0;
    private int mergeOperations = 0;
    private int killsProcessed = 0;
    
    // Cleanup lazy
    private int accessCount = 0;
    private static final int CLEANUP_THRESHOLD = 50;

    public StackedMobRegistry(KStacker plugin) {
        this.plugin = plugin;
    }

    /**
     * Enregistre ou met à jour le compteur d'un mob stacké
     */
    public void set(LivingEntity mob, int count) {
        UUID entityId = mob.getUniqueId();
        StackedMobData newData = new StackedMobData(mob, count);
        StackedMobData previous = stackedMobs.put(entityId, newData);
        
        if (previous == null) {
            totalMobsStacked += count;
            enqueuePeriodic(entityId);
        } else {
            totalMobsStacked += (count - previous.count);
            // Retirer du cache chunk précédent
            removeFromChunkCache(entityId, previous.chunkKey);
        }
        
        // Ajouter au cache chunk
        addToChunkCache(entityId, newData.chunkKey);
        maybeLazyCleanup();
    }
    
    /**
     * Fallback par UUID
     */
    public void set(UUID entityId, int count) {
        StackedMobData existing = stackedMobs.get(entityId);
        if (existing != null) {
            int previous = existing.count;
            existing.count = count;
            totalMobsStacked += (count - previous);
        }
    }

    /**
     * Ajoute au compteur d'un mob existant
     */
    public int add(UUID entityId, int amount) {
        StackedMobData data = stackedMobs.get(entityId);
        if (data != null) {
            data.count += amount;
            totalMobsStacked += amount;
            mergeOperations++;
            return data.count;
        }
        return amount;
    }

    /**
     * Décrémente le compteur d'un mob
     */
    public int decrement(UUID entityId) {
        StackedMobData data = stackedMobs.get(entityId);
        if (data == null) return 0;
        
        if (data.count <= 1) {
            remove(entityId);
            return 0;
        }
        
        data.count--;
        totalMobsStacked--;
        killsProcessed++;
        return data.count;
    }

    /**
     * Obtient le compteur (avec lazy cleanup)
     */
    public int get(UUID entityId) {
        StackedMobData data = stackedMobs.get(entityId);
        if (data == null) return 0;
        
        if (!data.isValid()) {
            remove(entityId);
            return 0;
        }
        return data.count;
    }

    public int getOrDefault(UUID entityId, int defaultValue) {
        int val = get(entityId);
        return val > 0 ? val : defaultValue;
    }

    public boolean contains(UUID entityId) {
        StackedMobData data = stackedMobs.get(entityId);
        if (data == null) return false;
        
        if (!data.isValid()) {
            remove(entityId);
            return false;
        }
        return true;
    }

    public boolean isStacked(UUID entityId) {
        return get(entityId) > 1;
    }

    public Integer remove(UUID entityId) {
        StackedMobData removed = stackedMobs.remove(entityId);
        if (removed != null) {
            totalMobsStacked -= removed.count;
            removeFromChunkCache(entityId, removed.chunkKey);
            discardPeriodic(entityId);
            return removed.count;
        }
        return null;
    }
    
    /**
     * Obtient l'entité mob depuis l'UUID
     */
    public LivingEntity getEntity(UUID entityId) {
        StackedMobData data = stackedMobs.get(entityId);
        if (data == null) return null;
        
        LivingEntity mob = data.getEntity();
        if (mob == null || !mob.isValid() || mob.isDead()) {
            remove(entityId);
            return null;
        }
        return mob;
    }
    
    /**
     * Obtient tous les mobs stackés valides
     */
    public Collection<LivingEntity> getAllStackedMobs() {
        List<LivingEntity> result = new ArrayList<>();
        Iterator<Map.Entry<UUID, StackedMobData>> it = stackedMobs.entrySet().iterator();
        
        while (it.hasNext()) {
            Map.Entry<UUID, StackedMobData> entry = it.next();
            StackedMobData data = entry.getValue();
            
            if (data.isValid()) {
                LivingEntity mob = data.getEntity();
                if (mob != null) result.add(mob);
            } else {
                totalMobsStacked -= data.count;
                removeFromChunkCache(entry.getKey(), data.chunkKey);
                it.remove();
            }
        }
        return result;
    }

    /**
     * Retourne une tranche équitable de représentants pour la passe périodique.
     * Les entrées valides sont remises en fin de file; les entrées supprimées
     * restent de simples tombstones jusqu'à leur rencontre. Le nombre total de
     * positions examinées est borné afin qu'un grand nettoyage ne crée pas de pic.
     */
    public synchronized List<LivingEntity> pollPeriodicCandidates(
            int maxCandidates, int maxQueueInspections) {
        if (maxCandidates <= 0 || maxQueueInspections <= 0 || periodicQueue.isEmpty()) {
            return Collections.emptyList();
        }

        List<LivingEntity> result = new ArrayList<>(Math.min(maxCandidates, 16));
        int inspected = 0;
        int inspectionLimit = Math.min(maxQueueInspections, periodicQueue.size());
        while (result.size() < maxCandidates
                && inspected < inspectionLimit
                && !periodicQueue.isEmpty()) {
            UUID entityId = periodicQueue.pollFirst();
            inspected++;
            if (entityId == null || !periodicQueued.contains(entityId)) {
                continue;
            }

            StackedMobData data = stackedMobs.get(entityId);
            LivingEntity mob = data != null ? data.getEntity() : null;
            if (data == null || mob == null || !data.isValid()) {
                if (data != null) {
                    stackedMobs.remove(entityId, data);
                    totalMobsStacked -= data.count;
                    removeFromChunkCache(entityId, data.chunkKey);
                }
                periodicQueued.remove(entityId);
                continue;
            }

            periodicQueue.offerLast(entityId);
            result.add(mob);
        }
        return result;
    }

    private synchronized void enqueuePeriodic(UUID entityId) {
        if (entityId != null && periodicQueued.add(entityId)) {
            periodicQueue.offerLast(entityId);
        }
    }

    private synchronized void discardPeriodic(UUID entityId) {
        periodicQueued.remove(entityId);
    }
    
    /**
     * Obtient les mobs stackés dans un chunk spécifique (optimisé)
     */
    public List<LivingEntity> getMobsInChunk(Chunk chunk) {
        long chunkKey = getChunkKey(chunk);
        Set<UUID> uuids = chunkCache.get(chunkKey);
        
        if (uuids == null || uuids.isEmpty()) {
            return Collections.emptyList();
        }
        
        List<LivingEntity> result = new ArrayList<>();
        Iterator<UUID> it = uuids.iterator();
        
        while (it.hasNext()) {
            UUID uuid = it.next();
            StackedMobData data = stackedMobs.get(uuid);
            
            if (data != null && data.isValid()) {
                LivingEntity mob = data.getEntity();
                if (mob != null) result.add(mob);
            } else {
                it.remove();
                if (data != null) {
                    stackedMobs.remove(uuid);
                    totalMobsStacked -= data.count;
                }
            }
        }
        return result;
    }
    
    // === Gestion du cache chunk ===

    private static long getChunkKey(Chunk chunk) {
        long coordinates = ((long) chunk.getX() << 32) | (chunk.getZ() & 0xFFFFFFFFL);
        UUID worldId = chunk.getWorld().getUID();
        long world = worldId.getMostSignificantBits() ^ worldId.getLeastSignificantBits();
        return coordinates ^ Long.rotateLeft(world, 17);
    }
    
    private void addToChunkCache(UUID entityId, long chunkKey) {
        chunkCache.computeIfAbsent(chunkKey, k -> ConcurrentHashMap.newKeySet()).add(entityId);
    }
    
    private void removeFromChunkCache(UUID entityId, long chunkKey) {
        Set<UUID> set = chunkCache.get(chunkKey);
        if (set != null) {
            set.remove(entityId);
            if (set.isEmpty()) {
                chunkCache.remove(chunkKey);
            }
        }
    }
    
    private void maybeLazyCleanup() {
        accessCount++;
        if (accessCount >= CLEANUP_THRESHOLD) {
            accessCount = 0;
            int cleaned = 0;
            Iterator<Map.Entry<UUID, StackedMobData>> it = stackedMobs.entrySet().iterator();
            while (it.hasNext() && cleaned < 10) {
                Map.Entry<UUID, StackedMobData> entry = it.next();
                StackedMobData data = entry.getValue();
                if (!data.isValid()) {
                    totalMobsStacked -= data.count;
                    removeFromChunkCache(entry.getKey(), data.chunkKey);
                    it.remove();
                    cleaned++;
                }
            }
            if (cleaned > 0 && plugin.getConfigManager().isDebug()) {
                plugin.debug("[MobRegistry] Lazy cleanup: " + cleaned + " entrées");
            }
        }
    }

    public void cleanup() {
        int removed = 0;
        Iterator<Map.Entry<UUID, StackedMobData>> it = stackedMobs.entrySet().iterator();
        
        while (it.hasNext()) {
            Map.Entry<UUID, StackedMobData> entry = it.next();
            StackedMobData data = entry.getValue();
            if (!data.isValid()) {
                totalMobsStacked -= data.count;
                removeFromChunkCache(entry.getKey(), data.chunkKey);
                it.remove();
                removed++;
            }
        }
        
        if (removed > 0 && plugin.getConfigManager().isDebug()) {
            plugin.debug("[MobRegistry] Cleanup: " + removed + " entrées orphelines supprimées");
        }
    }

    public void saveAll() {
        // Les mutations normales écrivent déjà le NBT. Le service vide avant
        // l'arrêt la seule file pouvant encore contenir des compteurs sales.
    }

    public void clear() {
        stackedMobs.clear();
        chunkCache.clear();
        synchronized (this) {
            periodicQueue.clear();
            periodicQueued.clear();
        }
        totalMobsStacked = 0;
    }

    public int size() {
        return stackedMobs.size();
    }

    public long getTotalMobsStacked() {
        return totalMobsStacked;
    }
    
    public long getTotalAmount() {
        return totalMobsStacked;
    }

    public int getMergeOperations() {
        return mergeOperations;
    }

    public int getKillsProcessed() {
        return killsProcessed;
    }

    public void resetStats() {
        mergeOperations = 0;
        killsProcessed = 0;
    }
}
