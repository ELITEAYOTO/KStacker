package me.krunsh.kstacker.mob;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import org.bukkit.entity.Creeper;
import org.bukkit.entity.LivingEntity;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;

import de.tr7zw.changeme.nbtapi.NBTEntity;

/** Lecture sans dependance compile-time des marqueurs poses par KSpawner. */
public final class MobProvenance {

    public static final String KSPAWNER_NBT_SOURCE = "KSpawnerSource";
    public static final String KSPAWNER_META_SOURCE = "kspawner-source";
    public static final String KSPAWNER_META_PASSIVE = "kspawner-passive";
    private static final Map<LivingEntity, Boolean> KSPAWNER_CACHE =
            Collections.synchronizedMap(new WeakHashMap<LivingEntity, Boolean>());

    private MobProvenance() {}

    public static boolean isKSpawnerMob(LivingEntity mob) {
        if (mob == null) return false;
        if (mob.hasMetadata(KSPAWNER_META_SOURCE)) {
            KSPAWNER_CACHE.put(mob, Boolean.TRUE);
            return true;
        }
        Boolean cached = KSPAWNER_CACHE.get(mob);
        if (cached != null) return cached;
        try {
            NBTEntity nbt = new NBTEntity(mob);
            boolean result = nbt.hasKey(KSPAWNER_NBT_SOURCE)
                    && nbt.getBoolean(KSPAWNER_NBT_SOURCE);
            KSPAWNER_CACHE.put(mob, result);
            return result;
        } catch (Throwable ignored) {
            KSPAWNER_CACHE.put(mob, Boolean.FALSE);
            return false;
        }
    }

    /**
     * Recopie la provenance quand KStacker doit recreer le reste d'une pile apres
     * une mort non interceptee. Le NBT est indispensable pour survivre aux
     * unloads de chunks et aux redemarrages; les metadata servent au tick courant.
     */
    public static void markAsKSpawnerMob(LivingEntity mob, Plugin owner) {
        if (mob == null || owner == null) return;
        mob.setMetadata(KSPAWNER_META_SOURCE, new FixedMetadataValue(owner, Boolean.TRUE));
        mob.setMetadata(KSPAWNER_META_PASSIVE, new FixedMetadataValue(owner, Boolean.TRUE));
        KSPAWNER_CACHE.put(mob, Boolean.TRUE);
        try {
            new NBTEntity(mob).setBoolean(KSPAWNER_NBT_SOURCE, true);
        } catch (Throwable ignored) {
            // KSpawner journalise deja l'indisponibilite du marqueur a la creation.
        }
    }

    /** Le NBT vanilla `ignited` couvre l'allumage force (silex/API). */
    public static boolean isForcedIgnited(Creeper creeper) {
        if (creeper == null) return false;
        try {
            NBTEntity nbt = new NBTEntity(creeper);
            return nbt.hasKey("ignited") && nbt.getBoolean("ignited");
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean shouldDisableAi(LivingEntity mob) {
        return !(mob instanceof Creeper) || isKSpawnerMob(mob);
    }
}
