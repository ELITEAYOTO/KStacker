package me.krunsh.kstacker.hook;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

import org.bukkit.Material;
import org.bukkit.World;

import me.krunsh.kstacker.KStacker;

/**
 * Optional KHopeSpigot direct-drop bridge.
 *
 * There is intentionally no compile-time dependency on KHopeSpigot. Reflection
 * is used only during registration/unregistration. Once registered, KHope calls
 * the bound MethodHandle directly on the item-production hot path.
 */
public final class KHopeDirectDropBridge {

    private static final String API_CLASS =
            "com.hpfxd.pandaspigot.api.SparrowDirectDropAPI";

    private static final MethodType OFFER_TYPE = MethodType.methodType(
            boolean.class,
            World.class,
            int.class, int.class, int.class,
            Material.class,
            short.class,
            int.class);

    private final KStacker plugin;

    private Method unregisterMethod;
    private boolean registered;

    public KHopeDirectDropBridge(KStacker plugin) {
        this.plugin = plugin;
    }

    /**
     * Registers the bound direct-drop handle when the KHope API is available.
     * Failure is safe: producers keep their normal vanilla EntityItem fallback.
     */
    public boolean register() {
        if (registered) {
            return true;
        }

        if (!plugin.getConfigManager().isItemStackingEnabled()
                || !plugin.getConfigManager().isItemDirectDropEnabled()
                || plugin.getRawSimpleItemInspector() == null
                || !plugin.getRawSimpleItemInspector().isAvailable()) {
            return false;
        }

        try {
            Class<?> apiClass = Class.forName(API_CLASS);

            MethodHandle offerHandle = MethodHandles.lookup()
                    .findVirtual(
                            KHopeDirectDropBridge.class,
                            "offer",
                            OFFER_TYPE)
                    .bindTo(this);

            Method registerMethod = apiClass.getMethod(
                    "register",
                    Object.class,
                    MethodHandle.class);

            Object result = registerMethod.invoke(
                    null,
                    this,
                    offerHandle);

            if (!(result instanceof Boolean)
                    || !((Boolean) result).booleanValue()) {
                plugin.getLogger().warning(
                        "[KHope] Direct-drop API already has another owner; "
                        + "KStacker fast-path disabled.");
                return false;
            }

            unregisterMethod = apiClass.getMethod(
                    "unregister",
                    Object.class);

            registered = true;

            plugin.debug(
                    "[KHope] Direct-drop bridge active (radius: "
                    + plugin.getConfigManager().getItemDirectDropMergeRadius()
                    + " blocks)");

            return true;

        } catch (ClassNotFoundException absent) {
            plugin.debug(
                    "[KHope] SparrowDirectDropAPI absent - vanilla item path retained.");
            return false;

        } catch (Throwable failure) {
            plugin.getLogger().warning(
                    "[KHope] Unable to register direct-drop bridge: "
                    + failure.getClass().getSimpleName()
                    + ": "
                    + failure.getMessage());

            unregisterMethod = null;
            registered = false;
            return false;
        }
    }

    /**
     * Unregisters only this plugin's ownership. This is important because the
     * server API retains the bound MethodHandle until explicitly released.
     */
    public void unregister() {
        Method method = unregisterMethod;

        unregisterMethod = null;
        registered = false;

        if (method == null) {
            return;
        }

        try {
            method.invoke(null, this);
        } catch (Throwable failure) {
            plugin.getLogger().warning(
                    "[KHope] Unable to unregister direct-drop bridge: "
                    + failure.getClass().getSimpleName()
                    + ": "
                    + failure.getMessage());
        }
    }

    public boolean isRegistered() {
        return registered;
    }

    /**
     * Hot path called by KHopeSpigot through the bound MethodHandle.
     *
     * true means the complete logical amount was consumed by already-existing
     * KStacker representatives. false leaves KHope free to execute its normal
     * EntityItem fallback.
     */
    public boolean offer(World world,
                         int x,
                         int y,
                         int z,
                         Material material,
                         short data,
                         int amount) {
        if (!registered) {
            return false;
        }

        return plugin.getItemStackService().tryDirectDrop(
                world,
                x,
                y,
                z,
                material,
                data,
                amount);
    }
}
