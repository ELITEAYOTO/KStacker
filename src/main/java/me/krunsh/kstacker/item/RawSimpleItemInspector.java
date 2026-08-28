package me.krunsh.kstacker.item;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Set;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Item;

import me.krunsh.kstacker.KStacker;

/**
 * Inspecte l'identite brute d'un EntityItem sans creer de Bukkit ItemStack ni
 * de wrapper NBT dans le hot path direct-drop.
 *
 * Tous les symboles CraftBukkit/NMS sont resolus une fois au demarrage. La
 * moindre incompatibilite desactive ensuite l'inspecteur et conserve le
 * fallback EntityItem normal de KHopeSpigot.
 */
public final class RawSimpleItemInspector {

    private static final String KSTACKER_AMOUNT = "kstacker-amount";
    private static final String SLOT = "Slot";

    private final KStacker plugin;
    private final Class<?> craftEntityClass;
    private final Class<?> entityItemClass;
    private final Class<?> nmsItemStackClass;
    private final Class<?> nmsItemClass;
    private final Class<?> nbtCompoundClass;

    private final MethodHandle getHandle;
    private final MethodHandle getItemStack;
    private final MethodHandle getItem;
    private final MethodHandle getData;
    private final MethodHandle getTag;
    private final MethodHandle getMaterial;
    private final MethodHandle getKeys;

    private volatile boolean available;

    private RawSimpleItemInspector(KStacker plugin,
                                   Class<?> craftEntityClass,
                                   Class<?> entityItemClass,
                                   Class<?> nmsItemStackClass,
                                   Class<?> nmsItemClass,
                                   Class<?> nbtCompoundClass,
                                   MethodHandle getHandle,
                                   MethodHandle getItemStack,
                                   MethodHandle getItem,
                                   MethodHandle getData,
                                   MethodHandle getTag,
                                   MethodHandle getMaterial,
                                   MethodHandle getKeys) {
        this.plugin = plugin;
        this.craftEntityClass = craftEntityClass;
        this.entityItemClass = entityItemClass;
        this.nmsItemStackClass = nmsItemStackClass;
        this.nmsItemClass = nmsItemClass;
        this.nbtCompoundClass = nbtCompoundClass;
        this.getHandle = getHandle;
        this.getItemStack = getItemStack;
        this.getItem = getItem;
        this.getData = getData;
        this.getTag = getTag;
        this.getMaterial = getMaterial;
        this.getKeys = getKeys;
        this.available = true;
    }

    public static RawSimpleItemInspector initialize(KStacker plugin) {
        try {
            String craftPackage = Bukkit.getServer().getClass().getPackage().getName();
            int separator = craftPackage.lastIndexOf('.');
            if (separator < 0 || separator == craftPackage.length() - 1) {
                throw new IllegalStateException("CraftBukkit package sans version: " + craftPackage);
            }

            String version = craftPackage.substring(separator + 1);
            String nmsPackage = "net.minecraft.server." + version;
            ClassLoader loader = Bukkit.getServer().getClass().getClassLoader();

            Class<?> craftEntity = Class.forName(
                    craftPackage + ".entity.CraftEntity", false, loader);
            Class<?> nmsEntity = Class.forName(
                    nmsPackage + ".Entity", false, loader);
            Class<?> entityItem = Class.forName(
                    nmsPackage + ".EntityItem", false, loader);
            Class<?> nmsItemStack = Class.forName(
                    nmsPackage + ".ItemStack", false, loader);
            Class<?> nmsItem = Class.forName(
                    nmsPackage + ".Item", false, loader);
            Class<?> nbtCompound = Class.forName(
                    nmsPackage + ".NBTTagCompound", false, loader);
            Class<?> craftMagicNumbers = Class.forName(
                    craftPackage + ".util.CraftMagicNumbers", false, loader);

            MethodHandles.Lookup lookup = MethodHandles.lookup();

            MethodHandle getHandle = adaptObjectGetter(
                    lookup,
                    craftEntity.getMethod("getHandle"));
            MethodHandle getItemStack = adaptObjectGetter(
                    lookup,
                    entityItem.getMethod("getItemStack"));
            MethodHandle getItem = adaptObjectGetter(
                    lookup,
                    nmsItemStack.getMethod("getItem"));
            MethodHandle getData = lookup.unreflect(
                    nmsItemStack.getMethod("getData"))
                    .asType(MethodType.methodType(int.class, Object.class));
            MethodHandle getTag = adaptObjectGetter(
                    lookup,
                    nmsItemStack.getMethod("getTag"));
            MethodHandle getMaterial = lookup.unreflect(
                    craftMagicNumbers.getMethod("getMaterial", nmsItem))
                    .asType(MethodType.methodType(Material.class, Object.class));
            MethodHandle getKeys = lookup.unreflect(
                    nbtCompound.getMethod("c"))
                    .asType(MethodType.methodType(Set.class, Object.class));

            // Validation explicite des signatures de retour attendues. Elle
            // empeche une methode homonyme incompatible d'entrer dans le hot path.
            if (!nmsEntity.isAssignableFrom(
                    craftEntity.getMethod("getHandle").getReturnType())
                    || !nmsItemStack.isAssignableFrom(
                    entityItem.getMethod("getItemStack").getReturnType())
                    || !nmsItem.isAssignableFrom(
                    nmsItemStack.getMethod("getItem").getReturnType())
                    || !nbtCompound.isAssignableFrom(
                    nmsItemStack.getMethod("getTag").getReturnType())) {
                throw new IllegalStateException("Signatures CraftBukkit/NMS inattendues");
            }

            return new RawSimpleItemInspector(
                    plugin,
                    craftEntity,
                    entityItem,
                    nmsItemStack,
                    nmsItem,
                    nbtCompound,
                    getHandle,
                    getItemStack,
                    getItem,
                    getData,
                    getTag,
                    getMaterial,
                    getKeys);

        } catch (Throwable failure) {
            plugin.getLogger().warning(
                    "[Items] Inspecteur NMS direct-drop indisponible; "
                    + "fallback normal conserve. Cause: "
                    + failure.getClass().getSimpleName()
                    + ": "
                    + failure.getMessage());
            return unavailable(plugin);
        }
    }

    private static RawSimpleItemInspector unavailable(KStacker plugin) {
        RawSimpleItemInspector inspector = new RawSimpleItemInspector(
                plugin,
                null, null, null, null, null,
                null, null, null, null, null, null, null);
        inspector.available = false;
        return inspector;
    }

    private static MethodHandle adaptObjectGetter(MethodHandles.Lookup lookup,
                                                  Method method)
            throws IllegalAccessException {
        return lookup.unreflect(method)
                .asType(MethodType.methodType(Object.class, Object.class));
    }

    public boolean isAvailable() {
        return available;
    }

    /**
     * Retourne vrai uniquement pour un representant strictement vanilla/simple.
     * Toute exception runtime desactive definitivement ce fast-path.
     */
    public boolean isSimpleIdentity(Item candidate,
                                    Material expectedMaterial,
                                    short expectedData) {
        if (!available || candidate == null || expectedMaterial == null) {
            return false;
        }

        try {
            if (!craftEntityClass.isInstance(candidate)) {
                return false;
            }

            Object nmsEntity = getHandle.invokeExact((Object) candidate);
            if (!entityItemClass.isInstance(nmsEntity)) {
                return false;
            }

            Object nmsStack = getItemStack.invokeExact(nmsEntity);
            if (!nmsItemStackClass.isInstance(nmsStack)) {
                return false;
            }

            Object rawItem = getItem.invokeExact(nmsStack);
            if (!nmsItemClass.isInstance(rawItem)) {
                return false;
            }

            Material actualMaterial = (Material) getMaterial.invokeExact(rawItem);
            int actualData = (int) getData.invokeExact(nmsStack);
            if (actualMaterial != expectedMaterial || actualData != (expectedData & 0xFFFF)) {
                return false;
            }

            Object tag = getTag.invokeExact(nmsStack);
            if (tag == null) {
                return true;
            }
            if (!nbtCompoundClass.isInstance(tag)) {
                return false;
            }

            Set<?> keys = (Set<?>) getKeys.invokeExact(tag);
            return hasOnlyInternalKeys(keys);

        } catch (Throwable failure) {
            disableAfterRuntimeFailure(failure);
            return false;
        }
    }

    static boolean hasOnlyInternalKeys(Set<?> keys) {
        if (keys == null) {
            return false;
        }

        int size = keys.size();
        if (size == 0) {
            return true;
        }
        if (size == 1) {
            return keys.contains(KSTACKER_AMOUNT) || keys.contains(SLOT);
        }
        return size == 2
                && keys.contains(KSTACKER_AMOUNT)
                && keys.contains(SLOT);
    }

    private void disableAfterRuntimeFailure(Throwable failure) {
        if (!available) {
            return;
        }
        available = false;
        plugin.getLogger().warning(
                "[Items] Inspecteur NMS direct-drop desactive apres erreur; "
                + "fallback normal conserve. Cause: "
                + failure.getClass().getSimpleName()
                + ": "
                + failure.getMessage());
    }
}
