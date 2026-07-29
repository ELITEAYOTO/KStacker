package me.krunsh.kstacker.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.metadata.FixedMetadataValue;

import me.krunsh.kstacker.KStacker;

/**
 * Listener pour les changements de monde
 * Protège contre les conflits avec MvInventories
 */
public class WorldChangeListener implements Listener {

    private final KStacker plugin;
    
    // Metadata key pour marquer les joueurs en transition
    public static final String META_WORLD_TRANSITION = "kstacker-world-transition";

    public WorldChangeListener(KStacker plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerChangeWorld(PlayerChangedWorldEvent event) {
        // Vérifier si la protection MvInventories est activée
        if (!plugin.getConfigManager().isMvInventoriesProtection()) {
            return;
        }
        
        Player player = event.getPlayer();
        int delayTicks = plugin.getConfigManager().getMvInventoriesDelay();
        
        // Marquer le joueur comme en transition
        player.setMetadata(META_WORLD_TRANSITION, new FixedMetadataValue(plugin, System.currentTimeMillis()));
        
        plugin.debug("[MvInventories] Joueur " + player.getName() + " change de monde: " 
            + event.getFrom().getName() + " -> " + player.getWorld().getName() 
            + " (délai: " + delayTicks + " ticks)");
        
        // Retirer le tag après le délai configuré
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                player.removeMetadata(META_WORLD_TRANSITION, plugin);
                plugin.debug("[MvInventories] Délai de transition terminé pour " + player.getName());
            }
        }, delayTicks);
    }

    /**
     * Vérifie si un joueur est en cours de transition de monde
     */
    public static boolean isInWorldTransition(Player player) {
        return player.hasMetadata(META_WORLD_TRANSITION);
    }
}
