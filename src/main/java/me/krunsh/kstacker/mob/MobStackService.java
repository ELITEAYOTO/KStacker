package me.krunsh.kstacker.mob;

import java.util.Collection;

import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.metadata.FixedMetadataValue;

import de.tr7zw.changeme.nbtapi.NBTEntity;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;
import me.krunsh.kstacker.registry.StackedMobRegistry;
import me.krunsh.kstacker.util.DisplayNameBuilder;

/**
 * Service principal de stacking de mobs
 * Gère le merge, la création et la mort des mobs stackés
 */
public class MobStackService {

    private final KStacker plugin;
    private final ConfigManager config;
    private final StackedMobRegistry registry;
    private final MobMergeLogic mergeLogic;
    private final DisplayNameBuilder displayBuilder;
    
    // Metadata keys
    public static final String META_COUNT = "kstacker-count";
    public static final String META_STACKED = "kstacker-mob";
    public static final String META_NO_MERGE = "kstacker-no-merge";
    public static final String META_CREEPER_ACTIVE = "kstacker-creeper-active";
    // Mob fantome spawn uniquement pour produire les drops/XP vanilla d'un kill dans le stack
    public static final String META_GHOST = "kstacker-ghost";
    // Sur un ghost: multiplicateur applique aux drops/XP (shift-kill = tuer tout le stack)
    public static final String META_KILL_MULTIPLIER = "kstacker-multiplier";
    public static final String META_ORIGIN_STACK_ID = "kstacker-origin-stack";
    
    // Rate limiting
    private int mergesThisTick = 0;
    private long lastTickTime = 0;

    public MobStackService(KStacker plugin) {
        this.plugin = plugin;
        this.config = plugin.getConfigManager();
        this.registry = plugin.getMobRegistry();
        this.mergeLogic = new MobMergeLogic(plugin);
        this.displayBuilder = new DisplayNameBuilder(plugin);
    }

    /**
     * Tente de stacker un mob nouvellement spawné
     * @return true si le mob a été fusionné et déjà supprimé par ce service
     */
    public boolean tryStack(LivingEntity newMob) {
        // Vérifier si stackable
        if (!mergeLogic.canStack(newMob)) {
            return false;
        }
        
        // Vérifier le monde/région
        if (!plugin.isStackingAllowed(newMob.getLocation())) {
            return false;
        }

        // Même sous rate-limit, le mob doit entrer dans le registre pour que la
        // passe périodique puisse le retrouver plus tard.
        registerNewStack(newMob, getStackCount(newMob));
        if (!canMergeThisTick()) return false;
        
        // Chercher le plus grand stack compatible dans le rayon
        int radius = config.getMobMergeRadius();
        LivingEntity largestStack = findLargestCompatibleStack(newMob, radius);
        
        if (largestStack != null) {
            return mergeInto(newMob, largestStack);
        } else {
            return false;
        }
    }

    /**
     * Trouve le plus grand stack compatible dans le rayon
     */
    private LivingEntity findLargestCompatibleStack(LivingEntity mob, int radius) {
        Collection<Entity> nearby = mob.getNearbyEntities(radius, radius, radius);
        
        LivingEntity largest = null;
        int largestCount = 0;
        
        for (Entity entity : nearby) {
            if (!(entity instanceof LivingEntity)) continue;
            if (entity.equals(mob)) continue;
            
            LivingEntity candidate = (LivingEntity) entity;
            
            // Vérifier si compatible pour merge
            if (!mergeLogic.canMerge(mob, candidate)) continue;
            
            // Obtenir le count
            int count = getStackCount(candidate);
            if (count > largestCount) {
                largestCount = count;
                largest = candidate;
            }
        }
        
        return largest;
    }

    /**
     * Merge un mob dans un stack existant
     */
    private boolean mergeInto(LivingEntity source, LivingEntity target) {
        int sourceCount = getStackCount(source);
        int targetCount = getStackCount(target);
        
        int newCount = MobStackAccounting.mergedTotal(
                targetCount, sourceCount, config.getMobMaxStackSize());
        if (newCount == targetCount) return false;

        applyCount(target, newCount);
        registry.remove(source.getUniqueId());
        source.remove();
        
        mergesThisTick++;
        
        plugin.debug("[Mobs] Merge: " + source.getType() + " x" + sourceCount + 
            " -> stack de " + targetCount + " = " + newCount);
        
        return true;
    }

    /**
     * Enregistre un nouveau mob comme stack
     */
    public void registerNewStack(LivingEntity mob, int count) {
        if (mob == null || mob.isDead() || !mob.isValid()) return;
        int runtime = registry.get(mob.getUniqueId());
        int persisted = getPersistedCount(mob);
        int total = Math.max(1, Math.max(count, Math.max(runtime, persisted)));
        applyCount(mob, total);
    }

    /**
     * Obtient le compteur d'un stack
     */
    public int getStackCount(LivingEntity mob) {
        // Registry d'abord
        int count = registry.get(mob.getUniqueId());
        if (count > 0) {
            return count;
        }
        
        // Fallback metadata
        if (mob.hasMetadata(META_COUNT)) {
            return mob.getMetadata(META_COUNT).get(0).asInt();
        }

        int persisted = getPersistedCount(mob);
        if (persisted > 0 && mob.isValid() && !mob.isDead()) {
            applyCount(mob, persisted);
            return persisted;
        }
        
        return 1;
    }

    /**
     * Décrémente le compteur d'un stack (quand un mob meurt).
     * NE TOUCHE PAS A LA SANTE. Le mob entrant est suppose mort ou en train de mourir ;
     * resetter sa sante pendant EntityDeathEvent peut le ressusciter en 1.8.8 et
     * provoquer une duplication d'entite + d'hologramme.
     * @return Le nouveau compteur (0 si dernier mob)
     */
    public int decrementStack(LivingEntity mob) {
        int current = getStackCount(mob);

        if (current <= 1) {
            registry.remove(mob.getUniqueId());
            return 0;
        }

        int newCount = MobStackAccounting.remainingAfterKills(current, 1);
        applyCount(mob, newCount);

        plugin.debug("[Mobs] Stack décrémenté: " + mob.getType() + " " + current + " -> " + newCount);
        return newCount;
    }

    /**
     * Decremente un stack de n unites d'un coup (Extra-Kill).
     * Si n >= count -> retire du registry et retourne 0 (le caller doit gerer la mort).
     */
    public int decrementStackBy(LivingEntity mob, int n) {
        if (n <= 1) return decrementStack(mob);
        int current = getStackCount(mob);
        int newCount = MobStackAccounting.remainingAfterKills(current, n);
        if (newCount <= 0) {
            registry.remove(mob.getUniqueId());
            return 0;
        }
        applyCount(mob, newCount);
        plugin.debug("[Mobs] Stack décrémenté x" + n + ": " + mob.getType() + " " + current + " -> " + newCount);
        return newCount;
    }

    /** Met a jour ensemble registre, metadata, NBT persistant et affichage. */
    private void applyCount(LivingEntity mob, int count) {
        if (mob == null || count <= 0) return;
        registry.set(mob, count);
        mob.setMetadata(META_STACKED, new FixedMetadataValue(plugin, true));
        mob.setMetadata(META_COUNT, new FixedMetadataValue(plugin, count));
        try {
            new NBTEntity(mob).setInteger("KStackerCount", count);
        } catch (Throwable failure) {
            plugin.debug("[Mobs] NBT compteur indisponible pour " + mob.getUniqueId()
                    + ": " + failure.getMessage());
        }
        updateDisplayName(mob, count);

        if (count > 1 && config.isMobDisableAI() && MobProvenance.shouldDisableAi(mob)
                && plugin.getNmsHandler().isSupported()) {
            plugin.getNmsHandler().disableAI(mob);
        }
    }

    private int getPersistedCount(LivingEntity mob) {
        if (mob == null) return 0;
        try {
            NBTEntity nbt = new NBTEntity(mob);
            return nbt.hasKey("KStackerCount") ? nbt.getInteger("KStackerCount") : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public void loadFromChunk(LivingEntity mob) {
        int persisted = getPersistedCount(mob);
        if (persisted > 0) applyCount(mob, persisted);
    }

    public void persist(LivingEntity mob) {
        if (mob == null) return;
        int count = registry.get(mob.getUniqueId());
        if (count > 0) applyCount(mob, count);
    }

    /**
     * Met à jour le display name d'un mob stacké
     */
    public void updateDisplayName(LivingEntity mob, int count) {
        if (count > 1) {
            String displayName = displayBuilder.buildMobDisplayName(mob.getType(), count);
            mob.setCustomName(displayName);
            mob.setCustomNameVisible(true);
        } else {
            // Retirer le nom custom si count = 1
            mob.setCustomName(null);
            mob.setCustomNameVisible(false);
        }
    }

    /**
     * Vérifie si un mob est stacké
     */
    public boolean isStacked(LivingEntity mob) {
        return registry.contains(mob.getUniqueId()) 
            || mob.hasMetadata(META_STACKED)
            || getPersistedCount(mob) > 0;
    }

    /**
     * Nettoie completement un stack (utilise lors d'un shift-kill instakill).
     * Retire du registry et efface les metadata + customName, sans declencher de respawn.
     */
    public void cleanupStack(LivingEntity mob) {
        registry.remove(mob.getUniqueId());
        if (mob.hasMetadata(META_COUNT)) mob.removeMetadata(META_COUNT, plugin);
        if (mob.hasMetadata(META_STACKED)) mob.removeMetadata(META_STACKED, plugin);
        if (mob.hasMetadata(META_NO_MERGE)) mob.removeMetadata(META_NO_MERGE, plugin);
        if (mob.hasMetadata(META_CREEPER_ACTIVE)) mob.removeMetadata(META_CREEPER_ACTIVE, plugin);
        try {
            NBTEntity nbt = new NBTEntity(mob);
            if (nbt.hasKey("KStackerCount")) nbt.removeKey("KStackerCount");
        } catch (Throwable ignored) {}
        mob.setCustomName(null);
        mob.setCustomNameVisible(false);
    }

    /**
     * Tâche périodique de merge (appelée par le scheduler)
     * OPTIMISÉ: Utilise le cache du registry au lieu de scanner tous les mondes
     */
    public void runPeriodicMerge() {
        if (!config.isMobStackingEnabled()) return;
        
        int radius = config.getMobMergeRadius();
        int merged = 0;
        int maxMerges = config.getMaxMergesPerTick();
        
        // OPTIMISATION: Utiliser getAllStackedMobs() qui retourne seulement les mobs valides
        // au lieu de scanner toutes les entités de tous les mondes
        for (LivingEntity mob : registry.getAllStackedMobs()) {
            // Vérifier le monde
            if (!config.isWorldEnabled(mob.getWorld().getName())) continue;
            
            // Ne pas traiter les mobs déjà en gros stacks
            if (getStackCount(mob) >= config.getMobMaxStackSize()) continue;
            
            // Vérifier si peut être stacké
            if (!mergeLogic.canStack(mob)) continue;
            
            // Chercher un stack plus grand
            LivingEntity larger = findLargerStack(mob, radius);
            
            if (larger != null) {
                if (mergeInto(mob, larger)) {
                    merged++;
                }
            }
            
            // Rate limiting
            if (merged >= maxMerges) {
                break;
            }
        }
        
        if (merged > 0) {
            plugin.debug("[Mobs] Merge périodique: " + merged + " mobs fusionnés");
        }
    }

    /**
     * Trouve un stack plus grand que le mob actuel.
     * 1) Recherche locale (rayon configurable, getNearbyEntities).
     * 2) Fallback chunk-wide via le chunkCache du registry : utile pour les
     *    mobs naturels disperses dans un meme chunk (cas signale par l'user).
     *    Tres peu couteux car on itere seulement les UUID indexes par chunk,
     *    pas toutes les entites du monde.
     */
    private LivingEntity findLargerStack(LivingEntity mob, int radius) {
        int myCount = getStackCount(mob);
        java.util.UUID myUuid = mob.getUniqueId();
        Collection<Entity> nearby = mob.getNearbyEntities(radius, radius, radius);

        LivingEntity tieCandidate = null;
        for (Entity entity : nearby) {
            if (!(entity instanceof LivingEntity)) continue;
            if (entity.equals(mob)) continue;

            LivingEntity candidate = (LivingEntity) entity;

            if (!mergeLogic.canMerge(mob, candidate)) continue;

            int candidateCount = getStackCount(candidate);
            if (candidateCount > myCount) return candidate;
            // Egalite : compareTo UUID symetrique. Si MON uuid > celui du candidat,
            // ALORS je dois fusionner DANS le candidat (lui est "primaire"). Sinon
            // c'est l'inverse et c'est au candidat de venir vers moi.
            // -> couvre le cas passifs x2+x2 qui ne se mergeaient pas (bug asymetrique).
            if (MobMergePolicy.candidateIsPreferred(
                    myCount, myUuid, candidateCount, candidate.getUniqueId())) {
                if (tieCandidate == null
                        || candidate.getUniqueId().compareTo(tieCandidate.getUniqueId()) < 0) {
                    tieCandidate = candidate;
                }
            }
        }
        if (tieCandidate != null) return tieCandidate;

        // ------- Phase 2 : chunk-wide via cache du registry -------
        if (!config.isMobChunkWideMerge()) return null;
        int chunkRadius = config.getMobChunkWideRadius();
        org.bukkit.Chunk center = mob.getLocation().getChunk();
        int cx = center.getX();
        int cz = center.getZ();
        org.bukkit.World w = mob.getWorld();
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                if (!w.isChunkLoaded(cx + dx, cz + dz)) continue;
                org.bukkit.Chunk c = w.getChunkAt(cx + dx, cz + dz);
                java.util.List<LivingEntity> mobs = registry.getMobsInChunk(c);
                for (LivingEntity candidate : mobs) {
                    if (candidate == null || candidate.equals(mob)) continue;
                    if (candidate.isDead() || !candidate.isValid()) continue;
                    if (!candidate.getWorld().equals(mob.getWorld())) continue;
                    if (!mergeLogic.canMerge(mob, candidate)) continue;
                    int cc = getStackCount(candidate);
                    if (cc > myCount) return candidate;
                    if (MobMergePolicy.candidateIsPreferred(
                            myCount, myUuid, cc, candidate.getUniqueId())) {
                        if (tieCandidate == null
                                || candidate.getUniqueId().compareTo(tieCandidate.getUniqueId()) < 0) {
                            tieCandidate = candidate;
                        }
                    }
                }
            }
        }
        return tieCandidate;
    }

    /**
     * Vérifie le rate limiting
     */
    private boolean canMergeThisTick() {
        long currentTime = System.currentTimeMillis();
        
        if (currentTime - lastTickTime > 50) {
            mergesThisTick = 0;
            lastTickTime = currentTime;
        }
        
        return mergesThisTick < config.getMaxMergesPerTick();
    }

    /**
     * Obtient la logique de merge
     */
    public MobMergeLogic getMergeLogic() {
        return mergeLogic;
    }
}
