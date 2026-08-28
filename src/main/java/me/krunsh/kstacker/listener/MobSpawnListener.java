package me.krunsh.kstacker.listener;

import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.mob.MobStackService;

/**
 * Listener pour le spawn de mobs
 * Tente de stacker les nouveaux mobs avec les existants
 * 
 * OPTIMISATION: Utilise le batch processor au lieu de créer des runnables individuels
 */
public class MobSpawnListener implements Listener {

    private final KStacker plugin;

    public MobSpawnListener(KStacker plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!plugin.getConfigManager().isMobStackingEnabled()) return;
        LivingEntity mob = event.getEntity();
        CreatureSpawnEvent.SpawnReason reason = event.getSpawnReason();
        
        // Ignorer les spawns par plugin avec nom custom (mobs spéciaux d'autres plugins)
        if (reason == CreatureSpawnEvent.SpawnReason.CUSTOM) {
            if (mob.getCustomName() != null && !mob.hasMetadata(MobStackService.META_STACKED)) {
                return;
            }
        }
        
        // OPTIMISATION: Ignorer les mobs déjà stackés (respawn de MobDeathListener) et les ghosts
        if (mob.hasMetadata(MobStackService.META_STACKED)
                || mob.hasMetadata(MobStackService.META_NO_MERGE)
                || mob.hasMetadata(MobStackService.META_GHOST)) {
            return;
        }
        
        // OPTIMISATION: Ajouter à la queue du batch processor
        // au lieu de créer un Runnable par mob
        plugin.getSpawnBatchProcessor().queueMob(mob);
    }
}
