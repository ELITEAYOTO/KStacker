package me.krunsh.kstacker.listener;

import org.bukkit.entity.Item;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemStackService;
import me.krunsh.kstacker.item.LogicalItemQuantity;

/**
 * Hopper / dropper / hopper-minecart picking up a stacked item entity.
 *
 * Comportement vanilla : le hopper ne lit que l'amount physique (souvent 1) de
 * l'item-entity, perdant le compteur virtuel Kstacker. Resultat : un stack de
 * 256 cobble dans une drop-zone n'entre dans le hopper qu'a hauteur de 1.
 *
 * On intercepte l'event : on calcule l'amount virtuel reel, on distribue dans
 * l'inventaire destination autant de stacks vanilla que possible, et on
 * decremente / supprime l'item-entity en consequence.
 */
public final class HopperPickupListener implements Listener {

    private final KStacker plugin;

    public HopperPickupListener(KStacker plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        Item entity = event.getItem();
        if (entity == null) return;

        // est-ce un item Kstacker ?
        ItemStackService itemService = plugin.getItemStackService();
        if (!itemService.isStacked(entity)) {
            return; // vanilla fait son travail
        }

        long virtualAmount = itemService.getStackAmount(entity);
        if (virtualAmount <= 0) return;

        // Retire uniquement le compteur interne; conserve NBT, CIT, nom et lore.
        ItemStack template = itemService.createInventoryTemplate(entity);
        int maxStack = template.getMaxStackSize();
        if (maxStack <= 0) maxStack = 64;

        Inventory dest = event.getInventory();
        long inserted = 0;
        long remaining = virtualAmount;
        while (remaining > 0) {
            int chunk = (int) Math.min(maxStack, remaining);
            ItemStack toAdd = template.clone();
            toAdd.setAmount(chunk);
            java.util.HashMap<Integer, ItemStack> leftover = dest.addItem(toAdd);
            if (leftover.isEmpty()) {
                inserted += chunk;
                remaining = LogicalItemQuantity.remainingAfterTransfer(remaining, chunk);
            } else {
                // calcul de ce qui a vraiment ete insere
                int notInserted = 0;
                for (ItemStack rem : leftover.values()) notInserted += rem.getAmount();
                int placed = chunk - notInserted;
                inserted += placed;
                remaining = LogicalItemQuantity.remainingAfterTransfer(remaining, placed);
                break; // hopper plein
            }
        }

        event.setCancelled(true);
        if (inserted <= 0) return; // rien insere => on laisse l'item tel quel

        if (remaining <= 0) {
            // tout insere : supprime l'entity
            itemService.removeStack(entity);
            entity.remove();
        } else {
            // partiel : on met a jour le compteur virtuel sur l'entity
            itemService.setVirtualAmount(entity, remaining);
        }
    }
}
