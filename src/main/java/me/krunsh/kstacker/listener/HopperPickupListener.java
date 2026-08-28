package me.krunsh.kstacker.listener;

import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryPickupItemEvent;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemStackService;
import me.krunsh.kstacker.item.ItemStackService.InventoryTransferChannel;

/** Transfert exact des stacks virtuels vers hoppers et minecarts-hoppers. */
public final class HopperPickupListener implements Listener {

    private final KStacker plugin;

    public HopperPickupListener(KStacker plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        Item entity = event.getItem();
        if (entity == null) return;

        ItemStackService itemService = plugin.getItemStackService();
        if (!itemService.isStacked(entity)) {
            return;
        }

        // Le hopper vanilla ne voit que le representant physique (amount=1).
        // KStacker gere donc seul le transfert logique complet ou partiel.
        event.setCancelled(true);
        itemService.transferToInventory(
                entity,
                event.getInventory(),
                event.getInventory().getSize(),
                InventoryTransferChannel.HOPPER);
    }
}
