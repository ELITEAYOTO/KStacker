package me.krunsh.kstacker.listener;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;

import de.tr7zw.changeme.nbtapi.NBTItem;
import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;
import me.krunsh.kstacker.mob.MobKillPolicy;
import me.krunsh.kstacker.mob.MobSnapshot;
import me.krunsh.kstacker.mob.MobKillAnchorGuard;
import me.krunsh.kstacker.mob.MobStackService;

/**
 * Intercepte les degats letaux sur un mob stacke (stack > 1) AVANT que le mob ne meure.
 * Comportement WildStacker-like :
 *   - 1 kill normal : decrement du stack (50 -> 49), drop loot/XP d'1 mob vanilla via un ghost.
 *   - Sneak ne modifie jamais le nombre tue.
 *   - ExtraKill peut retirer plusieurs unites et produit les gains de chaque unite.
 * Le mob original ne meurt jamais visuellement, sa sante est restauree au max.
 */
public class MobLethalDamageListener implements Listener {

    private final KStacker plugin;
    private final MobStackService stackService;
    private final MobKillAnchorGuard anchorGuard;

    public MobLethalDamageListener(KStacker plugin) {
        this.plugin = plugin;
        this.stackService = plugin.getMobStackService();
        this.anchorGuard = new MobKillAnchorGuard(plugin);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity)) return;

        LivingEntity mob = (LivingEntity) entity;

        // Eviter recursion : si on est sur un ghost qu'on est en train de damager nous-meme
        if (mob.hasMetadata(MobStackService.META_GHOST)) {
            return;
        }

        if (!stackService.isStacked(mob)) return;

        int count = stackService.getStackCount(mob);
        if (count <= 1) return;

        double finalDamage = event.getFinalDamage();
        double currentHealth = mob.getHealth();

        // Pas un coup letal -> laisser vanilla appliquer les degats normalement
        if (finalDamage < currentHealth) {
            return;
        }

        // Coup letal sur stack > 1 : on intercepte
        event.setCancelled(true);
        final Location representativeAnchor = mob.getLocation().clone();

        // Detection du killer. La posture du joueur n'influence jamais le compteur.
        Player killer = null;
        if (event instanceof EntityDamageByEntityEvent) {
            Entity damager = ((EntityDamageByEntityEvent) event).getDamager();
            if (damager instanceof Player) {
                killer = (Player) damager;
            }
        }

        int extraKillLevel = 0;
        int fixedKillsPerHit = 0;

        // Hook Kenchantement / Extra-Kill : si l'arme du joueur porte le NBT,
        // on tue (level + 1) ou fixed-kills-per-hit mobs d'un seul coup.
        if (killer != null) {
            ConfigManager cm = plugin.getConfigManager();
            if (cm != null && cm.isExtraKillEnabled()) {
                String tag = cm.getExtraKillNbtTag();
                if (tag != null && !tag.isEmpty()) {
                    ItemStack weapon = killer.getItemInHand();
                    if (weapon != null && weapon.getType() != Material.AIR) {
                        try {
                            NBTItem n = new NBTItem(weapon);
                            if (n.hasKey(tag)) {
                                int level = 0;
                                try { level = n.getInteger(tag); } catch (Throwable ignored) {}
                                if (level <= 0) {
                                try { if (n.getBoolean(tag)) level = 1; } catch (Throwable ignored) {}
                                }
                                if (level > 0) {
                                    extraKillLevel = level;
                                    fixedKillsPerHit = cm.getExtraKillFixed();
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            }
        }
        int killedCount = MobKillPolicy.killsForHit(count, extraKillLevel, fixedKillsPerHit);

        // Spawn d'un ghost pour produire les drops/XP vanilla via un EntityDeathEvent reel
        Location loc = mob.getLocation();
        EntityType type = mob.getType();
        Entity rawGhost = loc.getWorld().spawnEntity(loc, type);
        if (!(rawGhost instanceof LivingEntity)) {
            if (rawGhost != null) rawGhost.remove();
            // Fallback : si on ne peut pas spawner, on degrade en kill normal vanilla
            event.setCancelled(false);
            return;
        }
        LivingEntity ghost = (LivingEntity) rawGhost;

        ghost.setMetadata(MobStackService.META_GHOST, new FixedMetadataValue(plugin, true));
        ghost.setMetadata(MobStackService.META_NO_MERGE, new FixedMetadataValue(plugin, true));
        ghost.setMetadata(MobStackService.META_ORIGIN_STACK_ID,
                new FixedMetadataValue(plugin, mob.getUniqueId().toString()));
        if (killedCount > 1) {
            ghost.setMetadata(MobStackService.META_KILL_MULTIPLIER,
                    new FixedMetadataValue(plugin, killedCount));
        }

        // Recopier les attributs du mob original (age, couleur, taille, profession, ...)
        MobSnapshot.capture(mob).applyTo(ghost);

        // Le ghost doit rester un mécanisme serveur (drops, XP et événements),
        // jamais une seconde entité visible avec animation/particules de mort.
        if (plugin.getConfigManager().isMobHideGhostEffects()
                && plugin.getNmsHandler() != null) {
            plugin.getNmsHandler().hideTemporaryEntity(ghost);
        }

        // Tuer le ghost en propageant le killer pour le credit (mcMMO, stats, etc.)
        double lethal = ghost.getMaxHealth() * 100.0;
        try {
            if (killer != null) {
                ghost.damage(lethal, killer);
            } else {
                ghost.damage(lethal);
            }
        } catch (Throwable t) {
            ghost.setHealth(0);
        }
        // Securite : si le ghost survit malgre tout
        if (ghost.isValid() && !ghost.isDead()) {
            ghost.setHealth(0);
            if (ghost.isValid()) ghost.remove();
        }

        if (killedCount >= count) {
            // ExtraKill couvre les dernières unités du stack :
            // on supprime le stack et l'entite originale.
            stackService.cleanupStack(mob);
            mob.remove();
            plugin.debug("[Mobs] Full-kill " + type + " x" + count + " par "
                    + (killer != null ? killer.getName() : "?"));
        } else {
            // Kill partiel : decrement par killedCount (1 ou + via Extra-Kill)
            // + restauration de la sante du mob original.
            stackService.decrementStackBy(mob, killedCount);
            mob.setHealth(mob.getMaxHealth());
            if (plugin.getConfigManager().isMobKeepRepresentativePosition()) {
                anchorGuard.hold(
                        mob,
                        representativeAnchor,
                        plugin.getConfigManager().getMobRepresentativeAnchorTicks());
            }
            plugin.debug("[Mobs] Kill " + killedCount + " dans stack " + type + " " + count
                    + " -> " + (count - killedCount));
        }
    }

}
