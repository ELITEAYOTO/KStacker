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

import de.tr7zw.changeme.nbtapi.NBTEntity;
import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemStackService;
import me.krunsh.kstacker.mob.MobStackService;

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
        Chunk chunk = event.getChunk();
        
        // Scanner les entités du chunk pour restaurer les registries
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (!chunk.isLoaded()) return;
            
            int restoredItems = 0;
            int restoredMobs = 0;
            
            for (Entity entity : chunk.getEntities()) {
                // Items
                if (entity instanceof Item) {
                    Item item = (Item) entity;
                    
                    // Vérifier si l'item a un NBT kstacker-amount
                    try {
                        if (plugin.getItemStackService().hasPersistentAmount(item.getItemStack())) {
                            // Restaurer dans le registry
                            if (!plugin.getItemRegistry().contains(item.getUniqueId())) {
                                plugin.getItemStackService().loadFromChunk(item);
                                restoredItems++;
                            }
                        }
                    } catch (Exception e) {
                        // Ignorer les erreurs NBT
                    }
                }
                
                // Mobs
                if (entity instanceof LivingEntity && !(entity instanceof Player)) {
                    LivingEntity mob = (LivingEntity) entity;

                    try {
                        NBTEntity nbtEntity = new NBTEntity(mob);
                        if (nbtEntity.hasKey("KStackerCount")) {
                            if (!plugin.getMobRegistry().contains(mob.getUniqueId())) {
                                plugin.getMobStackService().loadFromChunk(mob);
                                restoredMobs++;
                            }
                        }
                    } catch (Exception e) {
                        // NBTEntity peut ne pas être supporté pour tous les types
                    }
                }
            }
            
            if (restoredItems > 0 || restoredMobs > 0) {
                plugin.debug("[Chunk] Restauré depuis " + chunk.getWorld().getName() 
                    + " [" + chunk.getX() + ", " + chunk.getZ() + "]: "
                    + restoredItems + " items, " + restoredMobs + " mobs");
            }

            // Cascade de fusion pour les stacks existants dans ce chunk.
            // Planifié 1 tick plus tard pour que tous les items soient bien chargés.
            if (restoredItems > 1) {
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (!chunk.isLoaded()) return;
                    for (Entity entity : chunk.getEntities()) {
                        if (!(entity instanceof Item)) continue;
                        Item item = (Item) entity;
                        if (!item.isValid() || item.isDead()) continue;
                        if (plugin.getItemRegistry().contains(item.getUniqueId())) {
                            plugin.getItemStackService().mergeNearbyIntoTarget(item);
                        }
                    }
                }, 1L);
            }
        }, 1L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkUnload(ChunkUnloadEvent event) {
        Chunk chunk = event.getChunk();
        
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
