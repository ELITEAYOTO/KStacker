package me.krunsh.kstacker.listener;

import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemSpawnEvent;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemStackService;

/**
 * Listener pour le spawn d'items au sol
 * Tente de stacker les items nouvellement créés
 * 
 * OPTIMISATION: Utilise le batch processor au lieu de créer des runnables individuels
 */
public class ItemSpawnListener implements Listener {

    private final KStacker plugin;
    private final ItemStackService itemService;

    public ItemSpawnListener(KStacker plugin) {
        this.plugin = plugin;
        this.itemService = plugin.getItemStackService();
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onItemSpawn(ItemSpawnEvent event) {
        if (!plugin.getConfigManager().isItemStackingEnabled()) return;
        Item item = event.getEntity();
        
        // Vérifier si c'est un monde autorisé
        if (!plugin.isStackingAllowed(item.getLocation())) {
            return;
        }
        
        // Vérifier si l'item peut être stacké
        if (!itemService.getMergeLogic().canStack(item.getItemStack())) {
            return;
        }
        
        // OPTIMISATION: Ajouter à la queue du batch processor
        // au lieu de créer un Runnable par item
        plugin.getSpawnBatchProcessor().queueItem(item);
    }
}
