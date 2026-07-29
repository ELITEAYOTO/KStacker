package me.krunsh.kstacker.task;

import java.util.Queue;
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
    private final Queue<LivingEntity> pendingMobs = new ConcurrentLinkedQueue<>();
    
    // Limites par tick
    private int maxItemsPerTick;
    private int maxMobsPerTick;
    
    // Statistiques
    private long itemsProcessed = 0;
    private long mobsProcessed = 0;

    public SpawnBatchProcessor(KStacker plugin) {
        this.plugin = plugin;
        updateLimits();
    }
    
    /**
     * Met à jour les limites depuis la config
     */
    public void updateLimits() {
        // Utiliser maxMergesPerTick comme base
        int maxMerges = plugin.getConfigManager().getMaxMergesPerTick();
        this.maxItemsPerTick = maxMerges * 2; // Items sont plus légers
        this.maxMobsPerTick = maxMerges;
    }

    /**
     * Ajoute un item à traiter pour le stacking
     */
    public void queueItem(Item item) {
        pendingItems.offer(item);
    }
    
    /**
     * Ajoute un mob à traiter pour le stacking
     */
    public void queueMob(LivingEntity mob) {
        pendingMobs.offer(mob);
    }
    
    /**
     * Exécuté chaque tick par le scheduler
     */
    @Override
    public void run() {
        processItems();
        processMobs();
    }
    
    /**
     * Traite les items en attente
     */
    private void processItems() {
        if (pendingItems.isEmpty()) return;
        
        ItemStackService itemService = plugin.getItemStackService();
        int processed = 0;
        
        while (processed < maxItemsPerTick && !pendingItems.isEmpty()) {
            Item item = pendingItems.poll();
            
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
            
            processed++;
            itemsProcessed++;
        }
    }
    
    /**
     * Traite les mobs en attente
     */
    private void processMobs() {
        if (pendingMobs.isEmpty()) return;
        
        MobStackService mobService = plugin.getMobStackService();
        int processed = 0;
        
        while (processed < maxMobsPerTick && !pendingMobs.isEmpty()) {
            LivingEntity mob = pendingMobs.poll();
            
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
            
            processed++;
            mobsProcessed++;
        }
    }
    
    /**
     * Obtient le nombre d'items en attente
     */
    public int getPendingItemCount() {
        return pendingItems.size();
    }
    
    /**
     * Obtient le nombre de mobs en attente
     */
    public int getPendingMobCount() {
        return pendingMobs.size();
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
    
    /**
     * Vide les queues (appelé lors du disable)
     */
    public void clear() {
        pendingItems.clear();
        pendingMobs.clear();
    }
}
