package me.krunsh.kstacker.listener;

import org.bukkit.Chunk;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;

import me.krunsh.kstacker.KStacker;

/**
 * Listener pour les chargements/déchargements de chunks
 * Recharge les registries depuis les NBT stockés sur les entités
 */
public class ChunkListener implements Listener {

    private final KStacker plugin;

    public ChunkListener(KStacker plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        plugin.getChunkRestoreProcessor().queueChunk(event.getChunk());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        plugin.getChunkRestoreProcessor().cancelChunk(chunk);
        
        int savedItems = 0;
        int savedMobs = 0;
        
        for (Entity entity : chunk.getEntities()) {
            // Sauvegarder le count dans les NBT pour les items
            if (entity instanceof Item) {
                Item item = (Item) entity;
                
                if (plugin.getItemRegistry().contains(item.getUniqueId())) {
                    // Le registre runtime est autoritaire; synchroniser son
                    // miroir NBT avant que l'entite quitte la memoire.
                    plugin.getItemStackService().persist(item);
                    savedItems++;
                }
            }
            
            // Sauvegarder pour les mobs
            if (entity instanceof LivingEntity && !(entity instanceof Player)) {
                LivingEntity mob = (LivingEntity) entity;
                
                if (plugin.getMobRegistry().contains(mob.getUniqueId())) {
                    plugin.getMobStackService().persist(mob);
                    savedMobs++;
                }
            }
        }
        
        if (savedItems > 0 || savedMobs > 0) {
            plugin.debug("[Chunk] Sauvegardé pour " + chunk.getWorld().getName() 
                + " [" + chunk.getX() + ", " + chunk.getZ() + "]: "
                + savedItems + " items, " + savedMobs + " mobs");
        }
    }
}
