package me.krunsh.kstacker.listener;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.mob.MobStackService;

/**
 * Listener pour les dégâts aux mobs stackés
 * Debug logging uniquement - la mort est gérée par MobDeathListener
 */
public class MobDamageListener implements Listener {

    private final KStacker plugin;
    private final MobStackService stackService;

    public MobDamageListener(KStacker plugin) {
        this.plugin = plugin;
        this.stackService = plugin.getMobStackService();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity)) return;
        
        LivingEntity mob = (LivingEntity) event.getEntity();
        
        // Logger pour debug uniquement
        if (plugin.getConfigManager().isDebug() && stackService.isStacked(mob)) {
            Entity damager = event.getDamager();
            String damagerName = (damager instanceof Player) 
                ? ((Player) damager).getName() 
                : damager.getType().toString();
            
            plugin.debug("[Mobs] Stack " + mob.getType() + " x" + stackService.getStackCount(mob) 
                + " attaqué par " + damagerName + " pour " + event.getFinalDamage() + " dégâts");
        }
    }
}
