package me.krunsh.kstacker.listener;

import org.bukkit.Material;
import org.bukkit.entity.Creeper;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.mob.MobProvenance;
import me.krunsh.kstacker.mob.MobStackService;

/** Empêche qu'un Creeper classique soit absorbé pendant son allumage. */
public final class CreeperStateListener implements Listener {

    private final KStacker plugin;

    public CreeperStateListener(KStacker plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onTarget(EntityTargetEvent event) {
        if (!(event.getEntity() instanceof Creeper)) return;
        Creeper creeper = (Creeper) event.getEntity();
        if (MobProvenance.isKSpawnerMob(creeper)) return;

        if (!event.isCancelled() && event.getTarget() != null) {
            markActive(creeper);
        } else if (!MobProvenance.isForcedIgnited(creeper)) {
            clearActive(creeper);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onPlayerInteract(PlayerInteractEntityEvent event) {
        if (event.isCancelled() || !(event.getRightClicked() instanceof Creeper)) return;
        Creeper creeper = (Creeper) event.getRightClicked();
        if (MobProvenance.isKSpawnerMob(creeper)) return;
        ItemStack hand = event.getPlayer().getItemInHand();
        if (hand != null && hand.getType() == Material.FLINT_AND_STEEL) {
            markActive(creeper);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
    public void onExplosionPrime(ExplosionPrimeEvent event) {
        if (event.getEntity() instanceof Creeper
                && !MobProvenance.isKSpawnerMob((Creeper) event.getEntity())) {
            markActive((Creeper) event.getEntity());
        }
    }

    private void markActive(Creeper creeper) {
        creeper.setMetadata(MobStackService.META_CREEPER_ACTIVE,
                new FixedMetadataValue(plugin, Boolean.TRUE));
    }

    private void clearActive(Creeper creeper) {
        if (creeper.hasMetadata(MobStackService.META_CREEPER_ACTIVE)) {
            creeper.removeMetadata(MobStackService.META_CREEPER_ACTIVE, plugin);
        }
    }
}
