package me.krunsh.kstacker.registry;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Item;

import me.krunsh.kstacker.KStacker;

/**
 * Registry des items stackés
 * Stocke la quantité logique TOTALE de chaque item entity, représentant inclus.
 *
 * L'index principal reste UUID -> données. Un index spatial secondaire
 * world UUID -> chunk -> UUID permet aux chemins de merge optimisés de chercher
 * uniquement les représentants plausibles sans World#getNearbyEntities.
 *
 * Les structures sont concurrentes afin de conserver le contrat thread-safe
 * historique du registry. Les opérations Bukkit sur Item restent toutefois
 * destinées au main thread.
 */
public class StackedItemRegistry {

    private final KStacker plugin;

    /**
     * Données d'un item stacké avec référence faible à l'entité.
     * Les coordonnées de chunk sont un cache spatial réparable.
     */
    private static class StackedItemData {
        final WeakReference<Item> entityRef;
        volatile long amount;
        volatile UUID worldId;
        volatile int chunkX;
        volatile int chunkZ;

        StackedItemData(Item entity, long amount) {
            this.entityRef = new WeakReference<>(entity);
            this.amount = amount;
            updateSpatialLocation(entity);
        }

        /**
         * Vérifie si l'entité est toujours valide (O(1)).
         */
        boolean isValid() {
            Item item = entityRef.get();
            return item != null && item.isValid() && !item.isDead();
        }

        Item getEntity() {
            return entityRef.get();
        }

        void updateSpatialLocation(Item item) {
            Location location = item.getLocation();
            World world = location.getWorld();
            this.worldId = world == null ? null : world.getUID();
            this.chunkX = location.getBlockX() >> 4;
            this.chunkZ = location.getBlockZ() >> 4;
        }
    }

    // Map UUID -> données du stack (avec WeakRef à l'entité)
    private final ConcurrentHashMap<UUID, StackedItemData> stackedItems =
            new ConcurrentHashMap<>();

    // Index secondaire : world UUID -> packed chunk key -> UUID des représentants.
    private final ConcurrentHashMap<UUID, ConcurrentHashMap<Long, Set<UUID>>> spatialIndex =
            new ConcurrentHashMap<>();

    // Statistiques
    private long totalItemsStacked = 0;
    private int mergeOperations = 0;

    // Cleanup lazy - compteur pour déclencher un cleanup partiel
    private int accessCount = 0;
    private static final int CLEANUP_THRESHOLD = 100;

    public StackedItemRegistry(KStacker plugin) {
        this.plugin = plugin;
    }

    /**
     * Enregistre ou met à jour la quantité d'un item stacké.
     * Maintient également l'index spatial secondaire.
     *
     * @param item L'entité Item (pour le cache)
     * @param amount La quantité
     */
    public void set(Item item, long amount) {
        if (item == null) return;
        if (amount <= 0) {
            remove(item.getUniqueId());
            return;
        }

        UUID entityId = item.getUniqueId();
        StackedItemData replacement = new StackedItemData(item, amount);
        StackedItemData previous = stackedItems.put(entityId, replacement);

        if (previous != null) {
            removeFromSpatialIndex(entityId, previous);
            totalItemsStacked += (amount - previous.amount);
        } else {
            totalItemsStacked += amount;
        }

        addToSpatialIndex(entityId, replacement);
        maybeLazyCleanup();
    }

    /**
     * Enregistre ou met à jour par UUID (fallback, préférer set(Item, long)).
     */
    public void set(UUID entityId, long amount) {
        if (amount <= 0) {
            remove(entityId);
            return;
        }
        StackedItemData existing = stackedItems.get(entityId);
        if (existing != null) {
            long previous = existing.amount;
            existing.amount = amount;
            totalItemsStacked += (amount - previous);
        }
        // Si l'entité n'existe pas encore, on ne peut rien faire sans Item.
    }

    /**
     * Ajoute une quantité à un item existant.
     */
    public long add(UUID entityId, long amount) {
        StackedItemData data = stackedItems.get(entityId);
        if (data != null) {
            data.amount += amount;
            totalItemsStacked += amount;
            mergeOperations++;
            return data.amount;
        }
        return amount;
    }

    /**
     * Obtient la quantité d'un item stacké (avec lazy cleanup).
     *
     * @return La quantité ou 0 si non trouvé/invalide
     */
    public long get(UUID entityId) {
        StackedItemData data = stackedItems.get(entityId);
        if (data == null) return 0L;

        // Lazy cleanup: si l'entité est morte, nettoyer.
        if (!data.isValid()) {
            remove(entityId);
            return 0L;
        }
        return data.amount;
    }

    /**
     * Obtient la quantité avec une valeur par défaut.
     */
    public long getOrDefault(UUID entityId, long defaultValue) {
        long val = get(entityId);
        return val > 0 ? val : defaultValue;
    }

    /**
     * Vérifie si un item est enregistré et valide.
     */
    public boolean contains(UUID entityId) {
        StackedItemData data = stackedItems.get(entityId);
        if (data == null) return false;

        // Lazy cleanup.
        if (!data.isValid()) {
            remove(entityId);
            return false;
        }
        return true;
    }

    /**
     * Retire un item du registry et de l'index spatial.
     */
    public Long remove(UUID entityId) {
        StackedItemData removed = stackedItems.remove(entityId);
        if (removed != null) {
            removeFromSpatialIndex(entityId, removed);
            totalItemsStacked -= removed.amount;
            return removed.amount;
        }
        return null;
    }

    /**
     * Obtient l'entité Item depuis l'UUID (si valide).
     */
    public Item getEntity(UUID entityId) {
        StackedItemData data = stackedItems.get(entityId);
        if (data == null) return null;

        Item item = data.getEntity();
        if (item == null || !item.isValid() || item.isDead()) {
            remove(entityId);
            return null;
        }

        repairSpatialLocation(entityId, data, item);
        return item;
    }

    /**
     * Retourne les représentants indexés dont le centre d'entité se trouve
     * dans la boîte axis-aligned demandée.
     *
     * Aucun chunk n'est chargé et aucun scan global d'entités n'est effectué.
     * Une entrée rencontrée avec un cache de chunk périmé est réparée
     * immédiatement. Une entrée déplacée hors des chunks consultés peut être
     * manquée jusqu'à son prochain accès/cleanup; cela ne change jamais la
     * quantité logique, seulement l'opportunité d'un merge fast-path.
     */
    public Collection<Item> getItemsInBox(World world,
                                          double x,
                                          double y,
                                          double z,
                                          double radius) {
        if (world == null || radius < 0.0D) {
            return Collections.emptyList();
        }

        UUID requestedWorldId = world.getUID();
        ConcurrentHashMap<Long, Set<UUID>> worldIndex =
                spatialIndex.get(requestedWorldId);
        if (worldIndex == null || worldIndex.isEmpty()) {
            return Collections.emptyList();
        }

        double minX = x - radius;
        double maxX = x + radius;
        double minY = y - radius;
        double maxY = y + radius;
        double minZ = z - radius;
        double maxZ = z + radius;

        int minChunkX = floorToBlock(minX) >> 4;
        int maxChunkX = floorToBlock(maxX) >> 4;
        int minChunkZ = floorToBlock(minZ) >> 4;
        int maxChunkZ = floorToBlock(maxZ) >> 4;

        List<Item> result = new ArrayList<>();

        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                Set<UUID> ids = worldIndex.get(chunkKey(chunkX, chunkZ));
                if (ids == null || ids.isEmpty()) {
                    continue;
                }

                for (UUID entityId : ids) {
                    StackedItemData data = stackedItems.get(entityId);
                    if (data == null) {
                        ids.remove(entityId);
                        continue;
                    }

                    Item item = data.getEntity();
                    if (item == null || !item.isValid() || item.isDead()) {
                        remove(entityId);
                        continue;
                    }

                    Location location = item.getLocation();
                    repairSpatialLocation(entityId, data, location);

                    // If this entry was encountered through a stale cell and
                    // migrated elsewhere, let the correct cell own this query.
                    // This prevents duplicates without allocating a visited set.
                    if (!sameUuid(data.worldId, requestedWorldId)
                            || data.chunkX != chunkX
                            || data.chunkZ != chunkZ) {
                        continue;
                    }

                    if (location.getWorld() != world) {
                        continue;
                    }

                    double itemX = location.getX();
                    double itemY = location.getY();
                    double itemZ = location.getZ();

                    if (itemX >= minX && itemX <= maxX
                            && itemY >= minY && itemY <= maxY
                            && itemZ >= minZ && itemZ <= maxZ) {
                        result.add(item);
                    }
                }
            }
        }

        return result;
    }

    /**
     * Obtient tous les items stackés valides.
     */
    public Collection<Item> getAllStackedItems() {
        List<Item> result = new ArrayList<>();
        Iterator<Map.Entry<UUID, StackedItemData>> it =
                stackedItems.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<UUID, StackedItemData> entry = it.next();
            UUID entityId = entry.getKey();
            StackedItemData data = entry.getValue();

            if (data.isValid()) {
                Item item = data.getEntity();
                if (item != null) {
                    repairSpatialLocation(entityId, data, item);
                    result.add(item);
                }
            } else {
                // Cleanup pendant l'itération.
                removeFromSpatialIndex(entityId, data);
                totalItemsStacked -= data.amount;
                it.remove();
            }
        }
        return result;
    }

    /**
     * Cleanup lazy - appelé périodiquement lors des accès.
     */
    private void maybeLazyCleanup() {
        accessCount++;
        if (accessCount >= CLEANUP_THRESHOLD) {
            accessCount = 0;

            // Cleanup partiel strictement borne : au plus 20 entrées
            // inspectées par déclenchement, qu'elles soient valides ou non.
            int inspected = 0;
            int cleaned = 0;
            Iterator<Map.Entry<UUID, StackedItemData>> it =
                    stackedItems.entrySet().iterator();

            while (it.hasNext() && inspected < 20) {
                Map.Entry<UUID, StackedItemData> entry = it.next();
                inspected++;

                UUID entityId = entry.getKey();
                StackedItemData data = entry.getValue();

                if (!data.isValid()) {
                    removeFromSpatialIndex(entityId, data);
                    totalItemsStacked -= data.amount;
                    it.remove();
                    cleaned++;
                }
            }

            if (cleaned > 0 && plugin.getConfigManager().isDebug()) {
                plugin.debug("[ItemRegistry] Lazy cleanup: "
                        + cleaned + " entrées");
            }
        }
    }

    /**
     * Nettoie les entrées invalides et répare les cellules des items déplacés.
     * O(n), appelé rarement par la tâche périodique existante.
     */
    public void cleanup() {
        int removed = 0;
        int moved = 0;

        Iterator<Map.Entry<UUID, StackedItemData>> it =
                stackedItems.entrySet().iterator();

        while (it.hasNext()) {
            Map.Entry<UUID, StackedItemData> entry = it.next();
            UUID entityId = entry.getKey();
            StackedItemData data = entry.getValue();

            if (!data.isValid()) {
                removeFromSpatialIndex(entityId, data);
                totalItemsStacked -= data.amount;
                it.remove();
                removed++;
                continue;
            }

            Item item = data.getEntity();
            if (item != null && repairSpatialLocation(entityId, data, item)) {
                moved++;
            }
        }

        if (plugin.getConfigManager().isDebug()) {
            if (removed > 0) {
                plugin.debug("[ItemRegistry] Cleanup: "
                        + removed + " entrées orphelines supprimées");
            }
            if (moved > 0) {
                plugin.debug("[ItemRegistry] Spatial repair: "
                        + moved + " représentants déplacés");
            }
        }
    }

    /**
     * Sauvegarde toutes les données.
     */
    public void saveAll() {
        // Chaque mutation valide écrit déjà le miroir NBT du représentant.
    }

    /**
     * Vide complètement le registry.
     */
    public void clear() {
        stackedItems.clear();
        spatialIndex.clear();
        totalItemsStacked = 0;
    }

    /**
     * Obtient le nombre d'items trackés.
     */
    public int size() {
        return stackedItems.size();
    }

    /**
     * Obtient le total d'items stackés.
     */
    public long getTotalItemsStacked() {
        return totalItemsStacked;
    }

    /**
     * Alias pour getTotalItemsStacked.
     */
    public long getTotalAmount() {
        return totalItemsStacked;
    }

    /**
     * Obtient le nombre d'opérations de merge.
     */
    public int getMergeOperations() {
        return mergeOperations;
    }

    /**
     * Réinitialise les statistiques.
     */
    public void resetStats() {
        mergeOperations = 0;
    }

    /**
     * Nombre de représentants actuellement présents dans l'index spatial.
     * Utilisé uniquement pour diagnostics/tests.
     */
    public int getSpatialEntryCount() {
        int total = 0;
        for (ConcurrentHashMap<Long, Set<UUID>> worldIndex
                : spatialIndex.values()) {
            for (Set<UUID> ids : worldIndex.values()) {
                total += ids.size();
            }
        }
        return total;
    }

    private void addToSpatialIndex(UUID entityId, StackedItemData data) {
        UUID worldId = data.worldId;
        if (worldId == null) return;

        ConcurrentHashMap<Long, Set<UUID>> worldIndex =
                spatialIndex.get(worldId);

        if (worldIndex == null) {
            ConcurrentHashMap<Long, Set<UUID>> created =
                    new ConcurrentHashMap<>();
            ConcurrentHashMap<Long, Set<UUID>> raced =
                    spatialIndex.putIfAbsent(worldId, created);
            worldIndex = raced == null ? created : raced;
        }

        long key = chunkKey(data.chunkX, data.chunkZ);
        Set<UUID> ids = worldIndex.get(key);

        if (ids == null) {
            Set<UUID> created = Collections.newSetFromMap(
                    new ConcurrentHashMap<UUID, Boolean>());
            Set<UUID> raced = worldIndex.putIfAbsent(key, created);
            ids = raced == null ? created : raced;
        }

        ids.add(entityId);
    }

    private void removeFromSpatialIndex(UUID entityId, StackedItemData data) {
        UUID worldId = data.worldId;
        if (worldId == null) return;

        ConcurrentHashMap<Long, Set<UUID>> worldIndex =
                spatialIndex.get(worldId);
        if (worldIndex == null) return;

        long key = chunkKey(data.chunkX, data.chunkZ);
        Set<UUID> ids = worldIndex.get(key);
        if (ids == null) return;

        ids.remove(entityId);

        if (ids.isEmpty()) {
            worldIndex.remove(key, ids);
        }
        if (worldIndex.isEmpty()) {
            spatialIndex.remove(worldId, worldIndex);
        }
    }

    /**
     * Répare la cellule secondaire si un item a bougé depuis son dernier set().
     *
     * @return true si une migration de cellule a été effectuée
     */
    private boolean repairSpatialLocation(UUID entityId,
                                          StackedItemData data,
                                          Item item) {
        return repairSpatialLocation(
                entityId,
                data,
                item.getLocation());
    }

    private boolean repairSpatialLocation(UUID entityId,
                                          StackedItemData data,
                                          Location location) {
        World world = location.getWorld();
        UUID actualWorldId = world == null ? null : world.getUID();
        int actualChunkX = location.getBlockX() >> 4;
        int actualChunkZ = location.getBlockZ() >> 4;

        if (sameUuid(data.worldId, actualWorldId)
                && data.chunkX == actualChunkX
                && data.chunkZ == actualChunkZ) {
            return false;
        }

        removeFromSpatialIndex(entityId, data);

        data.worldId = actualWorldId;
        data.chunkX = actualChunkX;
        data.chunkZ = actualChunkZ;

        addToSpatialIndex(entityId, data);
        return true;
    }

    private static boolean sameUuid(UUID a, UUID b) {
        return a == b || (a != null && a.equals(b));
    }

    private static long chunkKey(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xffffffffL);
    }

    private static int floorToBlock(double coordinate) {
        int integer = (int) coordinate;
        return coordinate < integer ? integer - 1 : integer;
    }
}
