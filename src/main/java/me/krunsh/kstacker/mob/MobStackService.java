package me.krunsh.kstacker.mob;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.metadata.FixedMetadataValue;

import de.tr7zw.changeme.nbtapi.NBTEntity;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;
import me.krunsh.kstacker.registry.StackedMobRegistry;
import me.krunsh.kstacker.task.MergeWorkBudget;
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
    // Sur un ghost : multiplicateur ExtraKill appliqué aux drops/XP.
    public static final String META_KILL_MULTIPLIER = "kstacker-multiplier";
    public static final String META_ORIGIN_STACK_ID = "kstacker-origin-stack";
    
    // Rate limiting
    private final MergeWorkBudget mergeWorkBudget = new MergeWorkBudget();
    private final Queue<UUID> pendingDirectPersistence = new ConcurrentLinkedQueue<>();
    private final Set<UUID> pendingDirectPersistenceIds = Collections.newSetFromMap(
            new ConcurrentHashMap<UUID, Boolean>());
    private int directAbsorptionsThisTick;
    private long directSpawnsAbsorbed;
    private long directMobsAbsorbed;
    private long directFallbacks;
    private long directPersistenceWrites;
    private long periodicStacksInspected;
    private long periodicBudgetStops;
    private long periodicRuns;
    private long periodicMaxRunNanos;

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
        if (!config.isMobStackingEnabled()) return false;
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
        Collection<LivingEntity> nearby = getRegisteredMobsInCube(mob, radius);
        
        LivingEntity largest = null;
        int largestCount = 0;
        
        for (LivingEntity candidate : nearby) {
            if (candidate.equals(mob)) continue;
            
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
                targetCount, sourceCount, config.getMobMaxStackSize(target.getType()));
        if (newCount == targetCount) return false;

        applyCount(target, newCount);
        registry.remove(source.getUniqueId());
        source.remove();
        
        mergeWorkBudget.recordMerge();
        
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

    /**
     * Pont public utilisé par KSpawner via réflexion, sans dépendance de JAR.
     * La transaction est tout-ou-rien : une cible existante, compatible et
     * disposant de toute la capacité demandée est engagée, sinon rien ne change.
     */
    public boolean tryAbsorbKSpawnerSpawn(LivingEntity prototype, int amount) {
        if (!config.isKSpawnerDirectMobStackEnabled()
                || prototype == null
                || amount <= 0
                || !MobProvenance.isKSpawnerMob(prototype)
                || directAbsorptionsThisTick >= config.getDirectMobMaxAbsorptionsPerTick()
                || !mergeLogic.canStack(prototype)
                || !plugin.isStackingAllowed(prototype.getLocation())) {
            directFallbacks++;
            return false;
        }

        LivingEntity target = findLargestDirectTarget(
                prototype, config.getMobMergeRadius(), amount);
        if (target == null) {
            directFallbacks++;
            return false;
        }

        int current = getStackCount(target);
        if (!MobStackAccounting.canAbsorbAll(
                current, amount, config.getMobMaxStackSize(target.getType()))) {
            directFallbacks++;
            return false;
        }

        // Le registre est la source de vérité immédiate. L'affichage et le NBT
        // sont regroupés par représentant au tick suivant pour éviter une écriture
        // NBT par mob lors d'une vague de spawner.
        registry.set(target, current + amount);
        queueDirectPersistence(target.getUniqueId());
        directAbsorptionsThisTick++;
        directSpawnsAbsorbed++;
        directMobsAbsorbed += amount;
        return true;
    }

    private LivingEntity findLargestDirectTarget(LivingEntity prototype,
                                                  int radius,
                                                  int amount) {
        Location origin = prototype.getLocation();
        World world = origin.getWorld();
        if (world == null) return null;

        double minX = origin.getX() - radius;
        double maxX = origin.getX() + radius;
        double minY = origin.getY() - radius;
        double maxY = origin.getY() + radius;
        double minZ = origin.getZ() - radius;
        double maxZ = origin.getZ() + radius;
        int minChunkX = ((int) Math.floor(minX)) >> 4;
        int maxChunkX = ((int) Math.floor(maxX)) >> 4;
        int minChunkZ = ((int) Math.floor(minZ)) >> 4;
        int maxChunkZ = ((int) Math.floor(maxZ)) >> 4;

        LivingEntity largest = null;
        int largestCount = 0;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) continue;
                Chunk chunk = world.getChunkAt(chunkX, chunkZ);
                for (LivingEntity candidate : registry.getMobsInChunk(chunk)) {
                    if (candidate == null || candidate.isDead() || !candidate.isValid()) continue;
                    Location candidateLocation = candidate.getLocation();
                    if (candidateLocation.getWorld() != world
                            || candidateLocation.getX() < minX || candidateLocation.getX() > maxX
                            || candidateLocation.getY() < minY || candidateLocation.getY() > maxY
                            || candidateLocation.getZ() < minZ || candidateLocation.getZ() > maxZ) {
                        continue;
                    }
                    if (!mergeLogic.canMerge(prototype, candidate)) continue;
                    int count = getStackCount(candidate);
                    if (!MobStackAccounting.canAbsorbAll(
                            count, amount, config.getMobMaxStackSize(candidate.getType()))) continue;
                    if (count > largestCount) {
                        largest = candidate;
                        largestCount = count;
                    }
                }
            }
        }
        return largest;
    }

    private void queueDirectPersistence(UUID entityId) {
        if (entityId != null && pendingDirectPersistenceIds.add(entityId)) {
            pendingDirectPersistence.offer(entityId);
        }
    }

    private void flushPendingDirectPersistence() {
        int max = config.getDirectMobMaxPersistedStacksPerTick();
        long started = System.nanoTime();
        int processed = 0;
        while (processed < max && !pendingDirectPersistence.isEmpty()) {
            if (processed > 0
                    && System.nanoTime() - started >= config.getDirectMobPersistenceTimeBudgetNanos()) {
                break;
            }
            UUID entityId = pendingDirectPersistence.poll();
            if (entityId == null) break;
            pendingDirectPersistenceIds.remove(entityId);
            persistDirectCounter(entityId);
            processed++;
        }
    }

    private boolean persistDirectCounter(UUID entityId) {
        LivingEntity target = registry.getEntity(entityId);
        if (target == null) return false;
        int count = registry.get(entityId);
        if (count <= 0) return false;
        applyCount(target, count);
        directPersistenceWrites++;
        return true;
    }

    /** Persiste uniquement les compteurs directs encore sales avant l'arrêt. */
    public int flushAllPendingDirectPersistence() {
        int written = 0;
        UUID entityId;
        while ((entityId = pendingDirectPersistence.poll()) != null) {
            pendingDirectPersistenceIds.remove(entityId);
            if (persistDirectCounter(entityId)) written++;
        }
        pendingDirectPersistenceIds.clear();
        return written;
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
        restoreFromChunk(mob);
    }

    /** Lit le NBT une seule fois et indique si un stack a réellement été restauré. */
    public boolean restoreFromChunk(LivingEntity mob) {
        int persisted = getPersistedCount(mob);
        if (persisted <= 0) return false;
        applyCount(mob, persisted);
        return true;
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
     * Nettoie complètement un stack lorsque sa dernière unité est tuée.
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

        periodicRuns++;
        long started = System.nanoTime();
        int radius = config.getMobMergeRadius();
        int merged = 0;
        int inspected = 0;
        int maxInspections = config.getMobPeriodicMaxStacksPerRun();

        // File circulaire persistante : chaque exécution ne voit qu'une tranche
        // bornée, puis la suivante reprend sur les autres stacks.
        for (LivingEntity mob : registry.pollPeriodicCandidates(
                maxInspections, Math.max(maxInspections, maxInspections * 4))) {
            if (inspected > 0
                    && System.nanoTime() - started >= config.getMobPeriodicTimeBudgetNanos()) {
                periodicBudgetStops++;
                break;
            }
            inspected++;
            // Vérifier le monde
            if (!config.isWorldEnabled(mob.getWorld().getName())) continue;
            
            // Ne pas traiter les mobs déjà en gros stacks
            if (getStackCount(mob) >= config.getMobMaxStackSize(mob.getType())) continue;
            
            // Vérifier si peut être stacké
            if (!mergeLogic.canStack(mob)) continue;

            // Le budget peut déjà avoir été consommé par les spawns du tick.
            if (!canMergeThisTick()) break;
            
            // Chercher un stack plus grand
            LivingEntity larger = findLargerStack(mob, radius);
            
            if (larger != null) {
                if (mergeInto(mob, larger)) {
                    merged++;
                }
            }
            
            // Le même budget de fusion est partagé avec les spawns du tick.
            if (!canMergeThisTick()) break;
        }

        periodicStacksInspected += inspected;
        long elapsed = System.nanoTime() - started;
        if (elapsed > periodicMaxRunNanos) periodicMaxRunNanos = elapsed;
        if (merged > 0) {
            plugin.debug("[Mobs] Merge périodique: " + merged + " mobs fusionnés");
        }
    }

    /**
     * Trouve un stack plus grand que le mob actuel.
     * 1) Recherche locale dans l'index KStacker (rayon configurable).
     * 2) Fallback chunk-wide via le chunkCache du registry : utile pour les
     *    mobs naturels disperses dans un meme chunk (cas signale par l'user).
     *    Tres peu couteux car on itere seulement les UUID indexes par chunk,
     *    pas toutes les entites du monde.
     */
    private LivingEntity findLargerStack(LivingEntity mob, int radius) {
        int myCount = getStackCount(mob);
        java.util.UUID myUuid = mob.getUniqueId();
        Collection<LivingEntity> nearby = getRegisteredMobsInCube(mob, radius);

        LivingEntity tieCandidate = null;
        for (LivingEntity candidate : nearby) {
            if (candidate.equals(mob)) continue;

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
     * Interroge seulement les représentants indexés dans des chunks déjà
     * chargés. Aucun scan de toutes les entités et aucun chargement de chunk.
     */
    private Collection<LivingEntity> getRegisteredMobsInCube(
            LivingEntity originMob,
            int radius) {
        Location origin = originMob.getLocation();
        World world = origin.getWorld();
        if (world == null) return Collections.emptyList();

        double minX = origin.getX() - radius;
        double maxX = origin.getX() + radius;
        double minY = origin.getY() - radius;
        double maxY = origin.getY() + radius;
        double minZ = origin.getZ() - radius;
        double maxZ = origin.getZ() + radius;
        int minChunkX = ((int) Math.floor(minX)) >> 4;
        int maxChunkX = ((int) Math.floor(maxX)) >> 4;
        int minChunkZ = ((int) Math.floor(minZ)) >> 4;
        int maxChunkZ = ((int) Math.floor(maxZ)) >> 4;

        Collection<LivingEntity> result = new ArrayList<>();
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!world.isChunkLoaded(chunkX, chunkZ)) continue;
                Chunk chunk = world.getChunkAt(chunkX, chunkZ);
                for (LivingEntity candidate : registry.getMobsInChunk(chunk)) {
                    if (candidate == null || candidate.isDead() || !candidate.isValid()) continue;
                    Location location = candidate.getLocation();
                    if (location.getWorld() != world) continue;
                    if (location.getX() >= minX && location.getX() <= maxX
                            && location.getY() >= minY && location.getY() <= maxY
                            && location.getZ() >= minZ && location.getZ() <= maxZ) {
                        result.add(candidate);
                    }
                }
            }
        }
        return result;
    }

    /**
     * Vérifie le rate limiting
     */
    private boolean canMergeThisTick() {
        return mergeWorkBudget.hasCapacity(config.getMaxMergesPerTick());
    }

    public void beginTick() {
        mergeWorkBudget.beginTick();
        directAbsorptionsThisTick = 0;
        flushPendingDirectPersistence();
    }

    public long getDirectSpawnsAbsorbed() { return directSpawnsAbsorbed; }
    public long getDirectMobsAbsorbed() { return directMobsAbsorbed; }
    public long getDirectFallbacks() { return directFallbacks; }
    public long getDirectPersistenceWrites() { return directPersistenceWrites; }
    public int getPendingDirectPersistenceCount() { return pendingDirectPersistenceIds.size(); }
    public long getPeriodicStacksInspected() { return periodicStacksInspected; }
    public long getPeriodicBudgetStops() { return periodicBudgetStops; }
    public long getPeriodicRuns() { return periodicRuns; }
    public double getPeriodicMaxRunMillis() { return periodicMaxRunNanos / 1_000_000.0D; }

    /**
     * Obtient la logique de merge
     */
    public MobMergeLogic getMergeLogic() {
        return mergeLogic;
    }
}
