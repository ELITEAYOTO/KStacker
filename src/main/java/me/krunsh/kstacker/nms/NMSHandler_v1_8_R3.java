package me.krunsh.kstacker.nms;

import me.krunsh.kstacker.KStacker;
import org.bukkit.entity.LivingEntity;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;

/**
 * Implémentation NMS pour 1.8.8 (v1_8_R3)
 * Désactive l'IA en vidant les pathfinder goals (100% reflection)
 */
public class NMSHandler_v1_8_R3 implements NMSHandler {

    private final KStacker plugin;
    private boolean supported = false;
    
    // Cached reflection
    private Method getHandleMethod;
    private Field goalSelectorField;
    private Field targetSelectorField;
    private Field goalListField;
    private Class<?> entityInsentientClass;
    private Method entityGetIdMethod;
    private Field entityWorldField;
    private Method worldGetTrackerMethod;
    private Method trackerBroadcastMethod;
    private Constructor<?> destroyPacketConstructor;
    private boolean temporaryEntityHidingSupported;

    public NMSHandler_v1_8_R3(KStacker plugin) {
        this.plugin = plugin;
        init();
    }

    private void init() {
        try {
            // Detect server version
            String packageName = org.bukkit.Bukkit.getServer().getClass().getPackage().getName();
            String version = packageName.substring(packageName.lastIndexOf('.') + 1);
            
            if (!version.equals("v1_8_R3")) {
                plugin.getLogger().warning("[NMS] Version détectée: " + version + " (attendu: v1_8_R3)");
                // Continue anyway, might work
            }
            
            String nmsPackage = "net.minecraft.server." + version;
            String craftPackage = "org.bukkit.craftbukkit." + version + ".entity";
            
            // Load classes
            Class<?> craftLivingEntityClass = Class.forName(craftPackage + ".CraftLivingEntity");
            Class<?> nmsEntityClass = Class.forName(nmsPackage + ".Entity");
            entityInsentientClass = Class.forName(nmsPackage + ".EntityInsentient");
            Class<?> pathfinderGoalSelectorClass = Class.forName(nmsPackage + ".PathfinderGoalSelector");
            
            // Get getHandle method
            getHandleMethod = craftLivingEntityClass.getMethod("getHandle");
            
            // Get goalSelector and targetSelector fields
            goalSelectorField = entityInsentientClass.getDeclaredField("goalSelector");
            goalSelectorField.setAccessible(true);
            
            targetSelectorField = entityInsentientClass.getDeclaredField("targetSelector");
            targetSelectorField.setAccessible(true);
            
            // Get the list field in PathfinderGoalSelector
            // In 1.8, it's "b" or "c" depending on obfuscation
            try {
                goalListField = pathfinderGoalSelectorClass.getDeclaredField("b");
            } catch (NoSuchFieldException e) {
                try {
                    goalListField = pathfinderGoalSelectorClass.getDeclaredField("c");
                } catch (NoSuchFieldException e2) {
                    // Try to find a Collection field
                    for (Field f : pathfinderGoalSelectorClass.getDeclaredFields()) {
                        if (Collection.class.isAssignableFrom(f.getType())) {
                            goalListField = f;
                            break;
                        }
                    }
                }
            }
            
            if (goalListField != null) {
                goalListField.setAccessible(true);
            }

            initTemporaryEntityHiding(nmsPackage, nmsEntityClass);
            
            supported = true;
            plugin.debug("[NMS] Handler " + version + " initialisé");
            
        } catch (ClassNotFoundException e) {
            plugin.getLogger().warning("[NMS] Classes NMS non trouvées - version incompatible");
            supported = false;
        } catch (NoSuchMethodException | NoSuchFieldException e) {
            plugin.getLogger().warning("[NMS] Méthode/Champ non trouvé: " + e.getMessage());
            supported = false;
        } catch (Exception e) {
            plugin.getLogger().warning("[NMS] Erreur d'initialisation: " + e.getMessage());
            supported = false;
        }
    }

    private void initTemporaryEntityHiding(String nmsPackage,
                                           Class<?> nmsEntity) {
        try {
            Class<?> packetClass = Class.forName(nmsPackage + ".Packet");
            Class<?> destroyPacketClass = Class.forName(
                    nmsPackage + ".PacketPlayOutEntityDestroy");
            Class<?> worldServerClass = Class.forName(nmsPackage + ".WorldServer");
            Class<?> entityTrackerClass = Class.forName(nmsPackage + ".EntityTracker");

            entityGetIdMethod = nmsEntity.getMethod("getId");
            entityWorldField = nmsEntity.getField("world");
            worldGetTrackerMethod = worldServerClass.getMethod("getTracker");
            trackerBroadcastMethod = entityTrackerClass.getMethod(
                    "a", nmsEntity, packetClass);
            destroyPacketConstructor = destroyPacketClass.getConstructor(int[].class);
            temporaryEntityHidingSupported = true;
        } catch (Throwable failure) {
            temporaryEntityHidingSupported = false;
            plugin.getLogger().warning(
                    "[NMS] Masquage des mobs temporaires indisponible: "
                    + failure.getClass().getSimpleName() + ": " + failure.getMessage());
        }
    }

    @Override
    public void disableAI(LivingEntity entity) {
        if (!supported) return;
        
        try {
            // Get NMS entity
            Object nmsEntity = getHandleMethod.invoke(entity);
            
            // Check if it's an EntityInsentient (has AI)
            if (!entityInsentientClass.isInstance(nmsEntity)) {
                return;
            }
            
            // Clear PathfinderGoals
            clearGoals(nmsEntity);
            
        } catch (Exception e) {
            plugin.debug("[NMS] Erreur désactivation IA: " + e.getMessage());
        }
    }

    @Override
    public void enableAI(LivingEntity entity) {
        if (!supported) return;
        // Cannot easily restore AI - mob would need to be respawned
    }

    @Override
    public boolean hideTemporaryEntity(LivingEntity entity) {
        if (!temporaryEntityHidingSupported || entity == null) return false;

        try {
            Object nmsEntity = getHandleMethod.invoke(entity);
            int entityId = ((Number) entityGetIdMethod.invoke(nmsEntity)).intValue();
            Object packet = destroyPacketConstructor.newInstance(
                    (Object) new int[] { entityId });
            Object nmsWorld = entityWorldField.get(nmsEntity);
            Object tracker = worldGetTrackerMethod.invoke(nmsWorld);
            trackerBroadcastMethod.invoke(tracker, nmsEntity, packet);
            return true;
        } catch (Throwable failure) {
            temporaryEntityHidingSupported = false;
            plugin.getLogger().warning(
                    "[NMS] Masquage des mobs temporaires désactivé après erreur: "
                    + failure.getClass().getSimpleName() + ": " + failure.getMessage());
            return false;
        }
    }

    /**
     * Clear pathfinder goals from an entity
     */
    private void clearGoals(Object nmsEntity) throws Exception {
        if (goalListField == null) return;
        
        // Get selectors
        Object goalSelector = goalSelectorField.get(nmsEntity);
        Object targetSelector = targetSelectorField.get(nmsEntity);
        
        // Clear lists
        if (goalSelector != null) {
            Object goalList = goalListField.get(goalSelector);
            if (goalList instanceof Collection) {
                ((Collection<?>) goalList).clear();
            }
        }
        
        if (targetSelector != null) {
            Object targetList = goalListField.get(targetSelector);
            if (targetList instanceof Collection) {
                ((Collection<?>) targetList).clear();
            }
        }
    }

    @Override
    public boolean isSupported() {
        return supported;
    }

    @Override
    public String getVersion() {
        try {
            String packageName = org.bukkit.Bukkit.getServer().getClass().getPackage().getName();
            return packageName.substring(packageName.lastIndexOf('.') + 1);
        } catch (Exception e) {
            return "unknown";
        }
    }
}
