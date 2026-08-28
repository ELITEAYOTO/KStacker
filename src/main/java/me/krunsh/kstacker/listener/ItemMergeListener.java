package me.krunsh.kstacker.listener;

import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemMergeEvent;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemMergeLogic;
import me.krunsh.kstacker.item.NativeItemMergePolicy;

/**
 * Gives KStacker exclusive ownership of eligible ground-item merges.
 *
 * Minecraft 1.8 otherwise merges the physical ItemStacks while KStacker also
 * processes their logical quantities on the following tick. Rapid CTRL-drop
 * bursts make both paths overlap. Cancelling the native merge keeps a single
 * accounting path; both entities are then queued once for KStacker.
 */
public final class ItemMergeListener implements Listener {

    private final KStacker plugin;
    private final ItemMergeLogic mergeLogic;

    public ItemMergeListener(KStacker plugin) {
        this.plugin = plugin;
        this.mergeLogic = plugin.getItemStackService().getMergeLogic();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onNativeItemMerge(ItemMergeEvent event) {
        Item source = event.getEntity();
        Item target = event.getTarget();

        if (source == null || target == null
                || source.isDead() || target.isDead()
                || !source.isValid() || !target.isValid()) {
            return;
        }

        boolean cancel = NativeItemMergePolicy.shouldCancel(
                plugin.getConfigManager().isItemStackingEnabled(),
                plugin.isStackingAllowed(source.getLocation()),
                plugin.isStackingAllowed(target.getLocation()),
                mergeLogic.canStack(source.getItemStack()),
                mergeLogic.canStack(target.getItemStack()));

        if (!cancel) {
            return;
        }

        event.setCancelled(true);

        // Queueing is de-duplicated by entity UUID. This also covers compatible
        // items restored from a chunk that were not produced by ItemSpawnEvent.
        plugin.getSpawnBatchProcessor().queueItem(source);
        plugin.getSpawnBatchProcessor().queueItem(target);
        plugin.getSpawnBatchProcessor().recordNativeItemMergePrevented();
    }
}
