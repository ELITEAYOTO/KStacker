package me.krunsh.kstacker.task;

import java.util.Collections;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemStackService;
import me.krunsh.kstacker.mob.MobStackService;

/**
 * Traitement par batch des spawns d'items et mobs
 * 
 * OPTIMISATION: Au lieu de créer un Runnable par spawn (beaucoup d'objets GC),
 * on utilise une queue et on traite par batch chaque tick.
 * Inspiré de WildStacker et RoseStacker.
 */
public class SpawnBatchProcessor implements Runnable {

    private final KStacker plugin;
    
    // Queues pour les entités à traiter
    private final Queue<Item> pendingItems = new ConcurrentLinkedQueue<>();
    private final Set<UUID> pendingItemIds = Collections.newSetFromMap(
            new ConcurrentHashMap<UUID, Boolean>());
    private final Queue<LivingEntity> pendingMobs = new ConcurrentLinkedQueue<>();
    private final Set<UUID> pendingMobIds = Collections.newSetFromMap(
            new ConcurrentHashMap<UUID, Boolean>());
    
    // Limites par tick
    private int maxItemsPerTick;
    private int maxMobsPerTick;
    private int maxPendingItems;
    private int maxPendingMobs;
    private long itemTimeBudgetNanos;
    private long mobTimeBudgetNanos;
    
    // Statistiques
    private long itemsProcessed = 0;
    private long mobsProcessed = 0;
    private long duplicateItemQueueOffers = 0;
    private long duplicateMobQueueOffers = 0;
    private long itemQueueOverflows = 0;
    private long mobQueueOverflows = 0;
    private long nativeItemMergesPrevented = 0;
    private int maximumPendingItems = 0;
    private int maximumPendingMobs = 0;

    public SpawnBatchProcessor(KStacker plugin) {
        this.plugin = plugin;
        updateLimits();
    }
    
    /**
     * Met à jour les limites depuis la config
     */
    public void updateLimits() {
        this.maxItemsPerTick = plugin.getConfigManager().getSpawnMaxItemsPerTick();
        this.maxMobsPerTick = plugin.getConfigManager().getSpawnMaxMobsPerTick();
        this.maxPendingItems = plugin.getConfigManager().getSpawnMaxPendingItems();
        this.maxPendingMobs = plugin.getConfigManager().getSpawnMaxPendingMobs();
        this.itemTimeBudgetNanos = plugin.getConfigManager().getSpawnItemTimeBudgetNanos();
        this.mobTimeBudgetNanos = plugin.getConfigManager().getSpawnMobTimeBudgetNanos();
    }

    /**
     * Ajoute un item à traiter pour le stacking
     */
    public boolean queueItem(Item item) {
        if (item == null) return false;

        UUID entityId = item.getUniqueId();
        if (!pendingItemIds.add(entityId)) {
            duplicateItemQueueOffers++;
            return false;
        }
        if (pendingItemIds.size() > maxPendingItems) {
            pendingItemIds.remove(entityId);
            itemQueueOverflows++;
            return false;
        }

        if (!pendingItems.offer(item)) {
            pendingItemIds.remove(entityId);
            return false;
        }
        maximumPendingItems = Math.max(maximumPendingItems, pendingItemIds.size());
        return true;
    }
    
    /**
     * Ajoute un mob à traiter pour le stacking
     */
    public boolean queueMob(LivingEntity mob) {
        if (mob == null) return false;

        UUID entityId = mob.getUniqueId();
        if (!pendingMobIds.add(entityId)) {
            duplicateMobQueueOffers++;
            return false;
        }
        if (pendingMobIds.size() > maxPendingMobs) {
            pendingMobIds.remove(entityId);
            mobQueueOverflows++;
            return false;
        }
        if (!pendingMobs.offer(mob)) {
            pendingMobIds.remove(entityId);
            return false;
        }
        maximumPendingMobs = Math.max(maximumPendingMobs, pendingMobIds.size());
        return true;
    }
    
    /**
     * Exécuté chaque tick par le scheduler
     */
    @Override
    public void run() {
        plugin.getItemStackService().beginTick();
        plugin.getMobStackService().beginTick();
        processItems();
        processMobs();
    }
    
    /**
     * Traite les items en attente
     */
    private void processItems() {
        if (pendingItems.isEmpty()) return;
        
        ItemStackService itemService = plugin.getItemStackService();
        int inspected = 0;
        long started = System.nanoTime();
        
        while (!pendingItems.isEmpty()
                && SpawnWorkBudget.canProcess(inspected, maxItemsPerTick,
                System.nanoTime() - started, itemTimeBudgetNanos)) {
            Item item = pendingItems.poll();
            inspected++;
            if (item != null) {
                pendingItemIds.remove(item.getUniqueId());
            }
            
            // Vérifier que l'item existe toujours
            if (item == null || !item.isValid() || item.isDead()) {
                continue;
            }
            
            // La transaction ItemStackService est seule proprietaire de la
            // suppression de source. La retirer ici permettait a la cascade de
            // compter cette meme entite deux fois avant sa suppression.
            ItemStackService.MergeResult result = itemService.tryStack(item);

            if (result.changed()) {
                plugin.debug("[Batch] Item fusionne: result=" + result);
            }
            
            itemsProcessed++;
        }
    }
    
    /**
     * Traite les mobs en attente
     */
    private void processMobs() {
        if (pendingMobs.isEmpty()) return;
        
        MobStackService mobService = plugin.getMobStackService();
        int inspected = 0;
        long started = System.nanoTime();
        
        while (!pendingMobs.isEmpty()
                && SpawnWorkBudget.canProcess(inspected, maxMobsPerTick,
                System.nanoTime() - started, mobTimeBudgetNanos)) {
            LivingEntity mob = pendingMobs.poll();
            inspected++;
            if (mob != null) {
                pendingMobIds.remove(mob.getUniqueId());
            }
            
            // Vérifier que le mob existe toujours
            if (mob == null || !mob.isValid() || mob.isDead()) {
                continue;
            }
            
            // Tenter le stack
            boolean merged = mobService.tryStack(mob);
            
            if (merged) {
                // MobStackService consomme la source dans la transaction afin
                // qu'elle ne reste jamais visible avec un compteur deja transfere.
                plugin.debug("[Batch] Mob fusionne: " + mob.getType());
            }
            
            mobsProcessed++;
        }
    }
    
    /**
     * Obtient le nombre d'items en attente
     */
    public int getPendingItemCount() {
        return pendingItemIds.size();
    }
    
    /**
     * Obtient le nombre de mobs en attente
     */
    public int getPendingMobCount() {
        return pendingMobIds.size();
    }
    
    /**
     * Obtient le total d'items traités
     */
    public long getItemsProcessed() {
        return itemsProcessed;
    }
    
    /**
     * Obtient le total de mobs traités
     */
    public long getMobsProcessed() {
        return mobsProcessed;
    }

    public long getDuplicateItemQueueOffers() {
        return duplicateItemQueueOffers;
    }

    public long getDuplicateMobQueueOffers() { return duplicateMobQueueOffers; }
    public long getItemQueueOverflows() { return itemQueueOverflows; }
    public long getMobQueueOverflows() { return mobQueueOverflows; }
    public int getMaximumPendingItems() { return maximumPendingItems; }
    public int getMaximumPendingMobs() { return maximumPendingMobs; }

    public long getNativeItemMergesPrevented() {
        return nativeItemMergesPrevented;
    }

    public void recordNativeItemMergePrevented() {
        nativeItemMergesPrevented++;
    }
    
    /**
     * Vide les queues (appelé lors du disable)
     */
    public void clear() {
        pendingItems.clear();
        pendingItemIds.clear();
        pendingMobs.clear();
        pendingMobIds.clear();
    }
}
