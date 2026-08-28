package me.krunsh.kstacker.listener;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

import org.bukkit.GameMode;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCreativeEvent;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.CreativeSyncWindow;

/**
 * Prevents the creative client from restoring a stale slot immediately after
 * KStacker committed a server-side pickup transaction.
 */
public final class CreativeInventorySyncGuard implements Listener, Runnable {

    private static final class GuardState {
        long expiryTick;
        boolean resyncPending;

        GuardState(long expiryTick) {
            this.expiryTick = expiryTick;
            this.resyncPending = true;
        }
    }

    private final KStacker plugin;
    private final Map<UUID, GuardState> guardedPlayers = new HashMap<>();

    private long currentTick;
    private long stalePacketsRejected;
    private long inventoryResyncs;

    public CreativeInventorySyncGuard(KStacker plugin) {
        this.plugin = plugin;
    }

    public void protect(Player player) {
        if (player == null
                || player.getGameMode() != GameMode.CREATIVE
                || !plugin.getConfigManager().isCreativeInventorySyncEnabled()) {
            return;
        }

        UUID playerId = player.getUniqueId();
        GuardState state = guardedPlayers.get(playerId);
        long expiry = CreativeSyncWindow.extend(
                state == null ? 0L : state.expiryTick,
                currentTick,
                plugin.getConfigManager().getCreativeInventoryGuardTicks());

        if (state == null) {
            guardedPlayers.put(playerId, new GuardState(expiry));
        } else {
            state.expiryTick = expiry;
            state.resyncPending = true;
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onCreativeInventory(InventoryCreativeEvent event) {
        HumanEntity human = event.getWhoClicked();
        if (!(human instanceof Player)) return;

        Player player = (Player) human;
        GuardState state = guardedPlayers.get(player.getUniqueId());
        if (state == null
                || !CreativeSyncWindow.isActive(currentTick, state.expiryTick)) {
            return;
        }

        // PlayerConnection will immediately resend the authoritative affected
        // slot for DENY. A full inventory sync is also queued for next tick.
        event.setResult(Event.Result.DENY);
        state.resyncPending = true;
        stalePacketsRejected++;
    }

    @Override
    public void run() {
        currentTick++;
        if (guardedPlayers.isEmpty()) return;

        Iterator<Map.Entry<UUID, GuardState>> iterator =
                guardedPlayers.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<UUID, GuardState> entry = iterator.next();
            GuardState state = entry.getValue();
            Player player = plugin.getServer().getPlayer(entry.getKey());

            if (player == null
                    || !player.isOnline()
                    || player.getGameMode() != GameMode.CREATIVE
                    || !plugin.getConfigManager().isCreativeInventorySyncEnabled()) {
                iterator.remove();
                continue;
            }

            if (state.resyncPending) {
                player.updateInventory();
                state.resyncPending = false;
                inventoryResyncs++;
            }

            if (!CreativeSyncWindow.isActive(currentTick, state.expiryTick)) {
                iterator.remove();
            }
        }
    }

    public long getStalePacketsRejected() {
        return stalePacketsRejected;
    }

    public long getInventoryResyncs() {
        return inventoryResyncs;
    }

    public int getGuardedPlayerCount() {
        return guardedPlayers.size();
    }

    public void clear() {
        guardedPlayers.clear();
    }
}
