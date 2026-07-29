package me.krunsh.kstacker.registry;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.entity.Item;

import me.krunsh.kstacker.KStacker;

/**
 * Registry des items stackés
 * Stocke la quantité logique TOTALE de chaque item entity, représentant inclus.
 * Thread-safe avec ConcurrentHashMap
 * 
 * OPTIMISATION: Utilise WeakReference pour cleanup O(1)
 * au lieu de scanner tous les mondes.
 */
public class StackedItemRegistry {

    private final KStacker plugin;
    
    /**
     * Données d'un item stacké avec référence faible à l'entité
     */
    private static class StackedItemData {
        final WeakReference<Item> entityRef;
        long amount;
        
        StackedItemData(Item entity, long amount) {
            this.entityRef = new WeakReference<>(entity);
            this.amount = amount;
        }
        
        /**
         * Vérifie si l'entité est toujours valide (O(1))
         */
        boolean isValid() {
            Item item = entityRef.get();
            return item != null && item.isValid() && !item.isDead();
        }
        
        Item getEntity() {
            return entityRef.get();
        }
    }
    
    // Map UUID -> données du stack (avec WeakRef à l'entité)
    private final Map<UUID, StackedItemData> stackedItems = new ConcurrentHashMap<>();
    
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
     * Enregistre ou met à jour la quantité d'un item stacké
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
        StackedItemData previous = stackedItems.put(entityId, new StackedItemData(item, amount));
        if (previous == null) {
            totalItemsStacked += amount;
        } else {
            totalItemsStacked += (amount - previous.amount);
        }
        maybeLazyCleanup();
    }
    
    /**
     * Enregistre ou met à jour par UUID (fallback, préférer set(Item, long))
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
        // Si l'entité n'existe pas encore, on ne peut rien faire sans Item
    }

    /**
     * Ajoute une quantité à un item existant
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
     * Obtient la quantité d'un item stacké (avec lazy cleanup)
     * @return La quantité ou 0 si non trouvé/invalide
     */
    public long get(UUID entityId) {
        StackedItemData data = stackedItems.get(entityId);
        if (data == null) return 0L;
        
        // Lazy cleanup: si l'entité est morte, nettoyer
        if (!data.isValid()) {
            remove(entityId);
            return 0L;
        }
        return data.amount;
    }

    /**
     * Obtient la quantité avec une valeur par défaut
     */
    public long getOrDefault(UUID entityId, long defaultValue) {
        long val = get(entityId);
        return val > 0 ? val : defaultValue;
    }

    /**
     * Vérifie si un item est enregistré et valide
     */
    public boolean contains(UUID entityId) {
        StackedItemData data = stackedItems.get(entityId);
        if (data == null) return false;
        
        // Lazy cleanup
        if (!data.isValid()) {
            remove(entityId);
            return false;
        }
        return true;
    }

    /**
     * Retire un item du registry
     */
    public Long remove(UUID entityId) {
        StackedItemData removed = stackedItems.remove(entityId);
        if (removed != null) {
            totalItemsStacked -= removed.amount;
            return removed.amount;
        }
        return null;
    }
    
    /**
     * Obtient l'entité Item depuis l'UUID (si valide)
     */
    public Item getEntity(UUID entityId) {
        StackedItemData data = stackedItems.get(entityId);
        if (data == null) return null;
        
        Item item = data.getEntity();
        if (item == null || !item.isValid() || item.isDead()) {
            remove(entityId);
            return null;
        }
        return item;
    }
    
    /**
     * Obtient tous les items stackés valides
     */
    public Collection<Item> getAllStackedItems() {
        List<Item> result = new ArrayList<>();
        Iterator<Map.Entry<UUID, StackedItemData>> it = stackedItems.entrySet().iterator();
        
        while (it.hasNext()) {
            Map.Entry<UUID, StackedItemData> entry = it.next();
            StackedItemData data = entry.getValue();
            
            if (data.isValid()) {
                Item item = data.getEntity();
                if (item != null) {
                    result.add(item);
                }
            } else {
                // Cleanup pendant l'itération
                totalItemsStacked -= data.amount;
                it.remove();
            }
        }
        return result;
    }
    
    /**
     * Cleanup lazy - appelé périodiquement lors des accès
     */
    private void maybeLazyCleanup() {
        accessCount++;
        if (accessCount >= CLEANUP_THRESHOLD) {
            accessCount = 0;
            // Cleanup partiel - seulement les 20 premières entrées invalides
            int cleaned = 0;
            Iterator<Map.Entry<UUID, StackedItemData>> it = stackedItems.entrySet().iterator();
            while (it.hasNext() && cleaned < 20) {
                StackedItemData data = it.next().getValue();
                if (!data.isValid()) {
                    totalItemsStacked -= data.amount;
                    it.remove();
                    cleaned++;
                }
            }
            if (cleaned > 0 && plugin.getConfigManager().isDebug()) {
                plugin.debug("[ItemRegistry] Lazy cleanup: " + cleaned + " entrées");
            }
        }
    }

    /**
     * Nettoie les entrées invalides (O(n) mais appelé rarement)
     */
    public void cleanup() {
        int removed = 0;
        Iterator<Map.Entry<UUID, StackedItemData>> it = stackedItems.entrySet().iterator();
        
        while (it.hasNext()) {
            StackedItemData data = it.next().getValue();
            if (!data.isValid()) {
                totalItemsStacked -= data.amount;
                it.remove();
                removed++;
            }
        }
        
        if (removed > 0 && plugin.getConfigManager().isDebug()) {
            plugin.debug("[ItemRegistry] Cleanup: " + removed + " entrées orphelines supprimées");
        }
    }

    /**
     * Sauvegarde toutes les données
     */
    public void saveAll() {
        // Les quantités sont stockées en NBT sur les entités
        // Donc rien à sauvegarder ici, mais on log les stats
        plugin.getLogger().info("[ItemRegistry] Fermé avec " + stackedItems.size() + " items trackés");
    }

    /**
     * Vide complètement le registry
     */
    public void clear() {
        stackedItems.clear();
        totalItemsStacked = 0;
    }

    /**
     * Obtient le nombre d'items trackés
     */
    public int size() {
        return stackedItems.size();
    }

    /**
     * Obtient le total d'items stackés
     */
    public long getTotalItemsStacked() {
        return totalItemsStacked;
    }
    
    /**
     * Alias pour getTotalItemsStacked
     */
    public long getTotalAmount() {
        return totalItemsStacked;
    }

    /**
     * Obtient le nombre d'opérations de merge
     */
    public int getMergeOperations() {
        return mergeOperations;
    }
    
    /**
     * Réinitialise les statistiques
     */
    public void resetStats() {
        mergeOperations = 0;
    }
}
