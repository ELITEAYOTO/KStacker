package me.krunsh.kstacker.listener;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.mob.MobProvenance;
import me.krunsh.kstacker.mob.MobSnapshot;
import me.krunsh.kstacker.mob.MobStackService;

/**
 * Listener pour la mort d'un mob.
 * 1) Ghost spawn par MobLethalDamageListener -> applique le multiplier sur drops + XP si present.
 * 2) Stack > 1 mort sans EntityDamageEvent (cas /kill, void, plugin externe) -> fallback historique :
 *    decrement + respawn d'une nouvelle entite au tick suivant.
 * 3) Dernier mob du stack (count <= 1) -> cleanup du registry.
 */
public class MobDeathListener implements Listener {

    private final KStacker plugin;
    private final MobStackService stackService;

    public MobDeathListener(KStacker plugin) {
        this.plugin = plugin;
        this.stackService = plugin.getMobStackService();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntityDeath(EntityDeathEvent event) {
        LivingEntity mob = event.getEntity();

        // Cas 1 : ghost -> appliquer le multiplicateur ExtraKill sur drops/XP.
        if (mob.hasMetadata(MobStackService.META_GHOST)) {
            if (mob.hasMetadata(MobStackService.META_KILL_MULTIPLIER)) {
                int mult = mob.getMetadata(MobStackService.META_KILL_MULTIPLIER).get(0).asInt();
                if (mult > 1) {
                    multiplyDrops(event, mult);
                    event.setDroppedExp(event.getDroppedExp() * mult);
                }
            }
            return;
        }

        if (!stackService.isStacked(mob)) {
            return;
        }

        int count = stackService.getStackCount(mob);

        if (count <= 1) {
            plugin.getMobRegistry().remove(mob.getUniqueId());
            return;
        }

        // Cas 2 : fallback - mort non interceptee par EntityDamageEvent
        plugin.debug("[Mobs] Mort fallback dans stack " + mob.getType() + " x" + count);

        final MobSnapshot snapshot = MobSnapshot.capture(mob);
        final Location loc = mob.getLocation();
        final EntityType type = mob.getType();
        final boolean fromKSpawner = MobProvenance.isKSpawnerMob(mob);

        int newCount = stackService.decrementStack(mob);
        if (newCount <= 0) {
            return;
        }

        final int finalCount = newCount;

        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (loc.getWorld() == null) return;

            Entity newMob = loc.getWorld().spawnEntity(loc, type);
            if (!(newMob instanceof LivingEntity)) {
                if (newMob != null) newMob.remove();
                return;
            }

            LivingEntity newLiving = (LivingEntity) newMob;
            newLiving.setMetadata(MobStackService.META_NO_MERGE,
                    new FixedMetadataValue(plugin, true));
            snapshot.applyTo(newLiving);
            if (fromKSpawner) {
                MobProvenance.markAsKSpawnerMob(newLiving, plugin);
            }
            stackService.registerNewStack(newLiving, finalCount);

            if (plugin.getConfigManager().isMobDisableAI()
                    && plugin.getNmsHandler().isSupported()
                    && MobProvenance.shouldDisableAi(newLiving)) {
                plugin.getNmsHandler().disableAI(newLiving);
            }

            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (newLiving.isValid()) {
                    newLiving.removeMetadata(MobStackService.META_NO_MERGE, plugin);
                }
            }, 1L);
        }, 1L);
    }

    /**
     * Multiplie chaque drop par le facteur en respectant le maxStackSize de chaque item.
     */
    private void multiplyDrops(EntityDeathEvent event, int multiplier) {
        List<ItemStack> drops = event.getDrops();
        List<ItemStack> expanded = new ArrayList<>();
        for (ItemStack drop : drops) {
            if (drop == null || drop.getType() == Material.AIR) continue;
            long total = (long) drop.getAmount() * (long) multiplier;
            int maxStack = Math.max(1, drop.getMaxStackSize());
            while (total > 0) {
                int amt = (int) Math.min(total, (long) maxStack);
                ItemStack copy = drop.clone();
                copy.setAmount(amt);
                expanded.add(copy);
                total -= amt;
            }
        }
        drops.clear();
        drops.addAll(expanded);
    }
}
