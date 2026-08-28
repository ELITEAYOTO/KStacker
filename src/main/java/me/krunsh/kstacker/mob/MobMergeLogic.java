package me.krunsh.kstacker.mob;

import org.bukkit.entity.Ageable;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Ocelot;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Wolf;
import org.bukkit.entity.Zombie;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;

/**
 * Logique de merge pour les mobs
 * Détermine si deux mobs peuvent être stackés ensemble
 */
public class MobMergeLogic {

    private final ConfigManager config;

    public MobMergeLogic(KStacker plugin) {
        this.config = plugin.getConfigManager();
    }

    /**
     * Vérifie si un mob peut être stacké (non blacklisté)
     */
    public boolean canStack(LivingEntity mob) {
        if (mob == null || mob.isDead()) {
            return false;
        }
        
        EntityType type = mob.getType();

        if (!config.isMobAllowedByCustomStackSizes(type)) {
            return false;
        }
        
        // 1. Blacklist de types
        if (config.isMobBlacklisted(type)) {
            return false;
        }
        
        // 2. Ignorer les mobs nommés
        if (config.isMobIgnoreNamed() && mob.getCustomName() != null) {
            // Sauf si c'est un nom KStacker
            if (!mob.hasMetadata(MobStackService.META_STACKED)) {
                return false;
            }
        }
        
        // 3. Ignorer les joueurs (évidemment)
        if (mob instanceof Player) {
            return false;
        }
        
        // 4. Ignorer les entités non-mob
        if (!isStackableMobType(type)) {
            return false;
        }
        
        // 5. Vérifier le tag no-merge
        if (mob.hasMetadata(MobStackService.META_NO_MERGE)) {
            return false;
        }

        // Un Creeper classique en phase de ciblage/allumage ne doit jamais etre
        // absorbe par une fusion periodique. Le NBT couvre aussi ignite() / silex.
        if (mob instanceof Creeper) {
            boolean active = mob.hasMetadata(MobStackService.META_CREEPER_ACTIVE);
            boolean ignited = MobProvenance.isForcedIgnited((Creeper) mob);
            if (!MobMergePolicy.canStackCreeper(active, ignited)) return false;
        }
        
        return true;
    }

    /**
     * Vérifie si deux mobs peuvent être mergés ensemble
     */
    public boolean canMerge(LivingEntity a, LivingEntity b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return false;
        
        // 1. Même type
        if (a.getType() != b.getType()) {
            return false;
        }

        // Ne jamais melanger un mob KSpawner passif avec un mob classique.
        // La provenance conditionne l'IA, le ciblage et, pour les Creepers,
        // le droit d'exploser : elle doit donc rester homogène pour tout type.
        if (!MobMergePolicy.hasCompatibleProvenance(
                MobProvenance.isKSpawnerMob(a), MobProvenance.isKSpawnerMob(b))) {
            return false;
        }
        
        // 2. Les deux doivent être stackables
        if (!canStack(a) || !canStack(b)) {
            return false;
        }
        
        // 3. Séparer bébés et adultes
        if (config.isMobSeparateBabies()) {
            if (!sameAge(a, b)) {
                return false;
            }
        }
        
        // 4. Comparer les attributs spécifiques
        return compareAttributes(a, b);
    }

    /**
     * Compare les attributs spécifiques selon le type de mob
     */
    private boolean compareAttributes(LivingEntity a, LivingEntity b) {
        EntityType type = a.getType();
        
        // Moutons - couleur
        if (type == EntityType.SHEEP && config.isCompareSheepColor()) {
            if (a instanceof Sheep && b instanceof Sheep) {
                Sheep sheepA = (Sheep) a;
                Sheep sheepB = (Sheep) b;
                if (sheepA.getColor() != sheepB.getColor()) {
                    return false;
                }
            }
        }
        
        // Villageois - profession
        if (type == EntityType.VILLAGER && config.isCompareVillagerProfession()) {
            if (a instanceof Villager && b instanceof Villager) {
                Villager villagerA = (Villager) a;
                Villager villagerB = (Villager) b;
                if (villagerA.getProfession() != villagerB.getProfession()) {
                    return false;
                }
            }
        }
        
        // Slimes / Magma Cubes - taille
        if ((type == EntityType.SLIME || type == EntityType.MAGMA_CUBE) && config.isCompareSlimeSize()) {
            if (a instanceof Slime && b instanceof Slime) {
                Slime slimeA = (Slime) a;
                Slime slimeB = (Slime) b;
                if (slimeA.getSize() != slimeB.getSize()) {
                    return false;
                }
            }
        }
        
        // Chevaux - variante
        if (type == EntityType.HORSE && config.isCompareHorseVariant()) {
            if (a instanceof Horse && b instanceof Horse) {
                Horse horseA = (Horse) a;
                Horse horseB = (Horse) b;
                if (horseA.getVariant() != horseB.getVariant()) {
                    return false;
                }
                if (horseA.getColor() != horseB.getColor()) {
                    return false;
                }
            }
        }
        
        // Loups - apprivoisés
        if (type == EntityType.WOLF) {
            if (a instanceof Wolf && b instanceof Wolf) {
                Wolf wolfA = (Wolf) a;
                Wolf wolfB = (Wolf) b;
                // Ne pas stacker les loups apprivoisés avec les sauvages
                if (wolfA.isTamed() != wolfB.isTamed()) {
                    return false;
                }
            }
        }
        
        // Ocelots - apprivoisés
        if (type == EntityType.OCELOT) {
            if (a instanceof Ocelot && b instanceof Ocelot) {
                Ocelot ocelotA = (Ocelot) a;
                Ocelot ocelotB = (Ocelot) b;
                if (ocelotA.isTamed() != ocelotB.isTamed()) {
                    return false;
                }
            }
        }
        
        return true;
    }

    /**
     * Vérifie si deux entités ont le même âge (bébé/adulte)
     */
    private boolean sameAge(LivingEntity a, LivingEntity b) {
        // Animaux (vaches, cochons, moutons, etc.)
        if (a instanceof Ageable && b instanceof Ageable) {
            Ageable ageableA = (Ageable) a;
            Ageable ageableB = (Ageable) b;
            return ageableA.isAdult() == ageableB.isAdult();
        }
        
        // Zombies
        if (a instanceof Zombie && b instanceof Zombie) {
            Zombie zombieA = (Zombie) a;
            Zombie zombieB = (Zombie) b;
            return zombieA.isBaby() == zombieB.isBaby();
        }
        
        return true;
    }

    /**
     * Vérifie si le type d'entité est un mob stackable
     */
    private boolean isStackableMobType(EntityType type) {
        switch (type) {
            // Mobs hostiles
            case ZOMBIE:
            case SKELETON:
            case CREEPER:
            case SPIDER:
            case CAVE_SPIDER:
            case ENDERMAN:
            case SLIME:
            case MAGMA_CUBE:
            case BLAZE:
            case GHAST:
            case WITCH:
            case SILVERFISH:
            case ENDERMITE:
            case GUARDIAN:
            // Mobs passifs
            case PIG:
            case COW:
            case SHEEP:
            case CHICKEN:
            case RABBIT:
            case SQUID:
            case BAT:
            case MUSHROOM_COW:
            // Autres
            case WOLF:
            case OCELOT:
            case HORSE:
            case VILLAGER:
            case IRON_GOLEM:
            case SNOWMAN:
            case PIG_ZOMBIE:
                return true;
            default:
                return false;
        }
    }
}
