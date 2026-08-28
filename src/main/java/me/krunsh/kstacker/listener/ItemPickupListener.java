package me.krunsh.kstacker.listener;

import org.bukkit.Sound;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPickupItemEvent;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemStackService;
import me.krunsh.kstacker.item.ItemStackService.InventoryTransferChannel;
import me.krunsh.kstacker.item.ItemStackService.InventoryTransferResult;

/** Ramassage exact des quantites virtuelles KStacker. */
public final class ItemPickupListener implements Listener {

    private static final int PLAYER_STORAGE_SLOTS = 36;

    private final KStacker plugin;
    private final ItemStackService itemService;

    public ItemPickupListener(KStacker plugin) {
        this.plugin = plugin;
        this.itemService = plugin.getItemStackService();
    }

    /**
     * HIGHEST laisse d'abord les protections metier refuser le ramassage.
     * Une fois pris en charge ici, l'evenement reste annule et aucun second
     * chemin vanilla ne peut crediter le representant physique en plus.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerPickup(PlayerPickupItemEvent event) {
        Player player = event.getPlayer();
        Item itemEntity = event.getItem();

        if (WorldChangeListener.isInWorldTransition(player)) {
            event.setCancelled(true);
            return;
        }

        if (!itemService.isStacked(itemEntity)) {
            return;
        }

        // KStacker devient l'unique proprietaire du transfert.
        event.setCancelled(true);

        InventoryTransferResult result = itemService.transferToInventory(
                itemEntity,
                player.getInventory(),
                PLAYER_STORAGE_SLOTS,
                InventoryTransferChannel.PLAYER);

        if (!result.changed()) {
            if (result.failed()) {
                // Resynchronise aussi le client apres un rollback de securite.
                player.updateInventory();
            }
            return;
        }

        if (!result.completed() && itemEntity.isValid() && !itemEntity.isDead()) {
            itemEntity.setPickupDelay(2);
        }

        // En 1.8, l'evenement vanilla est annule: forcer une seule synchro
        // apres le commit evite les piles fantomes cote client.
        if (plugin.getCreativeInventorySyncGuard() != null) {
            plugin.getCreativeInventorySyncGuard().protect(player);
        }
        player.updateInventory();

        float pitch = 1.0F + (float) (Math.random() - 0.5D) * 0.4F;
        player.playSound(
                player.getLocation(),
                Sound.ITEM_PICKUP,
                0.2F,
                pitch);

        plugin.debug("[Items] Ramassage valide: avant="
                + result.getBefore()
                + ", remis=" + result.getInserted()
                + ", reste=" + result.getRemaining());
    }
}
