package me.krunsh.kstacker.mob;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

import me.krunsh.kstacker.KStacker;

/**
 * Maintient brièvement le représentant d'un stack sur son point de mort.
 *
 * Une seule tâche traite toutes les ancres. Les frappes répétées prolongent
 * l'ancre existante au lieu de créer une nouvelle tâche ou de mémoriser une
 * position déjà déplacée. En dehors de cette courte fenêtre, la physique
 * vanilla (dont les poussées entre entités/joueurs) reste inchangée.
 */
public final class MobKillAnchorGuard implements Runnable {

    private static final Vector ZERO_VELOCITY = new Vector(0.0D, 0.0D, 0.0D);

    private final Map<UUID, AnchorState> anchors = new HashMap<>();

    public MobKillAnchorGuard(KStacker plugin) {
        plugin.getServer().getScheduler().runTaskTimer(plugin, this, 1L, 1L);
    }

    public void hold(LivingEntity mob, Location requestedAnchor, int ticks) {
        if (mob == null || requestedAnchor == null || ticks <= 0
                || mob.isDead() || !mob.isValid()
                || mob.getWorld() != requestedAnchor.getWorld()) {
            return;
        }

        UUID entityId = mob.getUniqueId();
        AnchorState existing = anchors.get(entityId);
        if (existing == null || existing.anchor.getWorld() != requestedAnchor.getWorld()) {
            existing = new AnchorState(mob, requestedAnchor.clone(), ticks);
            anchors.put(entityId, existing);
        } else {
            existing.mob = mob;
            existing.remainingTicks = Math.max(existing.remainingTicks, ticks);
        }

        restore(existing);
    }

    @Override
    public void run() {
        Iterator<AnchorState> iterator = anchors.values().iterator();
        while (iterator.hasNext()) {
            AnchorState state = iterator.next();
            if (!isUsable(state)) {
                iterator.remove();
                continue;
            }

            restore(state);
            state.remainingTicks--;
            if (state.remainingTicks <= 0) {
                iterator.remove();
            }
        }
    }

    private static boolean isUsable(AnchorState state) {
        return state != null && state.mob != null && state.anchor != null
                && state.remainingTicks > 0
                && !state.mob.isDead() && state.mob.isValid()
                && state.mob.getWorld() == state.anchor.getWorld();
    }

    private static void restore(AnchorState state) {
        LivingEntity mob = state.mob;
        mob.setVelocity(ZERO_VELOCITY);
        Location current = mob.getLocation();
        if (current.distanceSquared(state.anchor) > 0.0001D) {
            Location target = state.anchor.clone();
            target.setYaw(current.getYaw());
            target.setPitch(current.getPitch());
            mob.teleport(target);
        }
    }

    private static final class AnchorState {
        private LivingEntity mob;
        private final Location anchor;
        private int remainingTicks;

        private AnchorState(LivingEntity mob, Location anchor, int remainingTicks) {
            this.mob = mob;
            this.anchor = anchor;
            this.remainingTicks = remainingTicks;
        }
    }
}
