package me.krunsh.kstacker.command;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;

import me.krunsh.kstacker.KStacker;

/**
 * Commande principale du plugin KStacker
 * /kstacker <reload|stats|debug|help>
 */
public class KStackerCommand implements CommandExecutor, TabCompleter {

    private final KStacker plugin;
    
    private static final String PREFIX = ChatColor.GOLD + "[KStacker] " + ChatColor.GRAY;

    public KStackerCommand(KStacker plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("kstacker.admin")) {
            sender.sendMessage(PREFIX + ChatColor.RED + "Vous n'avez pas la permission.");
            return true;
        }
        
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }
        
        String subCommand = args[0].toLowerCase();
        
        switch (subCommand) {
            case "reload":
                handleReload(sender);
                break;
                
            case "stats":
                handleStats(sender);
                break;
                
            case "debug":
                handleDebug(sender);
                break;
                
            case "clear":
                handleClear(sender, args);
                break;
                
            case "help":
            default:
                sendHelp(sender);
                break;
        }
        
        return true;
    }

    private void handleReload(CommandSender sender) {
        sender.sendMessage(PREFIX + "Rechargement de la configuration...");
        
        long start = System.currentTimeMillis();
        
        // Recharge config + cycle unregister/register du bridge KHope.
        plugin.reload();
        
        // Mettre à jour les hooks
        if (plugin.getClearlagHook() != null) {
            plugin.getClearlagHook().updateSettings();
        }
        
        // Vider le cache WorldGuard (les régions blacklistées peuvent avoir changé)
        if (plugin.getWorldGuardHook() != null) {
            plugin.getWorldGuardHook().clearCache();
        }
        
        long time = System.currentTimeMillis() - start;
        sender.sendMessage(PREFIX + ChatColor.GREEN + "Configuration rechargée en " + time + "ms!");
    }

    private void handleStats(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "=== KStacker Stats ===");
        
        // Stats items
        int itemStacks = plugin.getItemRegistry().size();
        long totalItems = plugin.getItemRegistry().getTotalAmount();
        sender.sendMessage(PREFIX + "Items stackés: " + ChatColor.YELLOW + itemStacks + " stacks");
        sender.sendMessage(PREFIX + "Total items virtuels: " + ChatColor.YELLOW + formatNumber(totalItems));

        // Fast-path KHopeSpigot -> KStacker
        sender.sendMessage(ChatColor.GOLD + "=== Direct Drop ===");
        sender.sendMessage(PREFIX + "Drops absorbés: " + ChatColor.GREEN
                + formatNumber(plugin.getItemStackService().getDirectDropsAbsorbed()));
        sender.sendMessage(PREFIX + "Items absorbés: " + ChatColor.GREEN
                + formatNumber(plugin.getItemStackService().getDirectItemsAbsorbed()));
        sender.sendMessage(PREFIX + "EntityItem évités: " + ChatColor.GREEN
                + formatNumber(plugin.getItemStackService().getDirectEntitySpawnsAvoided()));
        sender.sendMessage(PREFIX + "Fusions Minecraft bloquées: " + ChatColor.GREEN
                + formatNumber(plugin.getSpawnBatchProcessor().getNativeItemMergesPrevented()));
        sender.sendMessage(PREFIX + "Doublons de file évités: " + ChatColor.GREEN
                + formatNumber(plugin.getSpawnBatchProcessor().getDuplicateItemQueueOffers()
                + plugin.getSpawnBatchProcessor().getDuplicateMobQueueOffers()));
        sender.sendMessage(PREFIX + "Files spawn: " + ChatColor.YELLOW
                + plugin.getSpawnBatchProcessor().getPendingItemCount() + " items / "
                + plugin.getSpawnBatchProcessor().getPendingMobCount() + " mobs"
                + ChatColor.GRAY + " | pics: " + ChatColor.YELLOW
                + plugin.getSpawnBatchProcessor().getMaximumPendingItems() + " / "
                + plugin.getSpawnBatchProcessor().getMaximumPendingMobs());
        sender.sendMessage(PREFIX + "Surcharges refusées (fallback vanilla): "
                + (plugin.getSpawnBatchProcessor().getItemQueueOverflows()
                + plugin.getSpawnBatchProcessor().getMobQueueOverflows() == 0L
                ? ChatColor.GREEN : ChatColor.YELLOW)
                + formatNumber(plugin.getSpawnBatchProcessor().getItemQueueOverflows()
                + plugin.getSpawnBatchProcessor().getMobQueueOverflows()));

        // Transactions de ramassage exactes
        sender.sendMessage(ChatColor.GOLD + "=== Ramassages ===");
        sender.sendMessage(PREFIX + "Joueur: " + ChatColor.GREEN
                + formatNumber(plugin.getItemStackService().getPlayerInventoryTransfers())
                + ChatColor.GRAY + " passages / " + ChatColor.YELLOW
                + formatNumber(plugin.getItemStackService().getPlayerItemsTransferred())
                + ChatColor.GRAY + " items remis");
        sender.sendMessage(PREFIX + "Hopper: " + ChatColor.GREEN
                + formatNumber(plugin.getItemStackService().getHopperInventoryTransfers())
                + ChatColor.GRAY + " passages / " + ChatColor.YELLOW
                + formatNumber(plugin.getItemStackService().getHopperItemsTransferred())
                + ChatColor.GRAY + " items remis");
        sender.sendMessage(PREFIX + "Ramassages partiels: " + ChatColor.YELLOW
                + formatNumber(plugin.getItemStackService().getPartialInventoryTransfers()));
        sender.sendMessage(PREFIX + "Restaurations de sécurité: "
                + (plugin.getItemStackService().getInventoryTransferRollbacks() == 0L
                ? ChatColor.GREEN : ChatColor.RED)
                + formatNumber(plugin.getItemStackService().getInventoryTransferRollbacks()));

        sender.sendMessage(ChatColor.GOLD + "=== Créatif 1.8 ===");
        sender.sendMessage(PREFIX + "Anciens slots bloqués: " + ChatColor.GREEN
                + formatNumber(plugin.getCreativeInventorySyncGuard()
                .getStalePacketsRejected()));
        sender.sendMessage(PREFIX + "Inventaires resynchronisés: " + ChatColor.GREEN
                + formatNumber(plugin.getCreativeInventorySyncGuard()
                .getInventoryResyncs()));

        sender.sendMessage(ChatColor.GOLD + "=== Restauration chunks ===");
        sender.sendMessage(PREFIX + "Chunks: " + ChatColor.YELLOW
                + formatNumber(plugin.getChunkRestoreProcessor().getChunksCompleted())
                + ChatColor.GRAY + " terminés / " + ChatColor.YELLOW
                + formatNumber(plugin.getChunkRestoreProcessor().getPendingChunkCount())
                + ChatColor.GRAY + " en attente");
        sender.sendMessage(PREFIX + "Entités inspectées: " + ChatColor.YELLOW
                + formatNumber(plugin.getChunkRestoreProcessor().getEntitiesInspected())
                + ChatColor.GRAY + " | restaurées: " + ChatColor.GREEN
                + formatNumber(plugin.getChunkRestoreProcessor().getItemsRestored())
                + ChatColor.GRAY + " items, " + ChatColor.GREEN
                + formatNumber(plugin.getChunkRestoreProcessor().getMobsRestored())
                + ChatColor.GRAY + " mobs");
        sender.sendMessage(PREFIX + "Pic de file chunks: " + ChatColor.YELLOW
                + formatNumber(plugin.getChunkRestoreProcessor().getMaximumPending())
                + ChatColor.GRAY + " | abandonnés: "
                + (plugin.getChunkRestoreProcessor().getChunksDiscarded() == 0L
                ? ChatColor.GREEN : ChatColor.YELLOW)
                + formatNumber(plugin.getChunkRestoreProcessor().getChunksDiscarded()));
        
        // Stats mobs
        int mobStacks = plugin.getMobRegistry().size();
        long totalMobs = plugin.getMobRegistry().getTotalAmount();
        sender.sendMessage(PREFIX + "Mobs stackés: " + ChatColor.YELLOW + mobStacks + " stacks");
        sender.sendMessage(PREFIX + "Total mobs virtuels: " + ChatColor.YELLOW + formatNumber(totalMobs));
        sender.sendMessage(ChatColor.GOLD + "=== KSpawner direct ===");
        sender.sendMessage(PREFIX + "Spawns absorbés: " + ChatColor.GREEN
                + formatNumber(plugin.getMobStackService().getDirectSpawnsAbsorbed())
                + ChatColor.GRAY + " | mobs ajoutés: " + ChatColor.GREEN
                + formatNumber(plugin.getMobStackService().getDirectMobsAbsorbed()));
        sender.sendMessage(PREFIX + "Retours au spawn normal: " + ChatColor.YELLOW
                + formatNumber(plugin.getMobStackService().getDirectFallbacks())
                + ChatColor.GRAY + " | NBT en attente: " + ChatColor.YELLOW
                + formatNumber(plugin.getMobStackService().getPendingDirectPersistenceCount()));
        sender.sendMessage(PREFIX + "Écritures NBT regroupées: " + ChatColor.GREEN
                + formatNumber(plugin.getMobStackService().getDirectPersistenceWrites()));
        sender.sendMessage(PREFIX + "Fusion périodique: " + ChatColor.YELLOW
                + formatNumber(plugin.getMobStackService().getPeriodicStacksInspected())
                + ChatColor.GRAY + " stacks inspectés / " + ChatColor.YELLOW
                + formatNumber(plugin.getMobStackService().getPeriodicRuns())
                + ChatColor.GRAY + " passages");
        sender.sendMessage(PREFIX + "Arrêts sur budget: " + ChatColor.YELLOW
                + formatNumber(plugin.getMobStackService().getPeriodicBudgetStops())
                + ChatColor.GRAY + " | pire passage interne: " + ChatColor.YELLOW
                + String.format("%.3fms", plugin.getMobStackService().getPeriodicMaxRunMillis()));
        
        // Économies d'entités
        long savedEntities = (totalItems - itemStacks) + (totalMobs - mobStacks);
        sender.sendMessage(PREFIX + "Entités économisées: " + ChatColor.GREEN + formatNumber(savedEntities));
        
        // Hooks
        sender.sendMessage(ChatColor.GOLD + "=== Hooks ===");
        sender.sendMessage(PREFIX + "WorldGuard: " + getStatusColor(plugin.getWorldGuardHook().isEnabled()));
        sender.sendMessage(PREFIX + "ClearLag: " + getStatusColor(plugin.getClearlagHook() != null && plugin.getClearlagHook().isEnabled()));
        sender.sendMessage(PREFIX + "KHope direct-drop: " + getStatusColor(
                plugin.getKHopeDirectDropBridge() != null
                        && plugin.getKHopeDirectDropBridge().isRegistered()));
        sender.sendMessage(PREFIX + "Inspecteur NMS direct-drop: " + getStatusColor(
                plugin.getRawSimpleItemInspector() != null
                        && plugin.getRawSimpleItemInspector().isAvailable()));
        sender.sendMessage(PREFIX + "NMS (" + plugin.getNmsHandler().getVersion() + "): " + getStatusColor(plugin.getNmsHandler().isSupported()));
    }

    private void handleDebug(CommandSender sender) {
        boolean current = plugin.getConfigManager().isDebugMode();
        boolean newValue = !current;
        
        // Toggle le debug
        plugin.getConfigManager().setDebugMode(newValue);
        
        sender.sendMessage(PREFIX + "Mode debug: " + (newValue ? ChatColor.GREEN + "ACTIVÉ" : ChatColor.RED + "DÉSACTIVÉ"));
    }

    private void handleClear(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(PREFIX + "Usage: /kstacker clear <items|mobs|all>");
            return;
        }
        
        String type = args[1].toLowerCase();
        
        switch (type) {
            case "items":
                int itemsCleared = plugin.getItemRegistry().size();
                plugin.getItemRegistry().clear();
                sender.sendMessage(PREFIX + ChatColor.YELLOW + itemsCleared + " stacks d'items supprimés du registry.");
                break;
                
            case "mobs":
                int mobsCleared = plugin.getMobRegistry().size();
                plugin.getMobRegistry().clear();
                sender.sendMessage(PREFIX + ChatColor.YELLOW + mobsCleared + " stacks de mobs supprimés du registry.");
                break;
                
            case "all":
                int total = plugin.getItemRegistry().size() + plugin.getMobRegistry().size();
                plugin.getItemRegistry().clear();
                plugin.getMobRegistry().clear();
                sender.sendMessage(PREFIX + ChatColor.YELLOW + total + " stacks supprimés du registry.");
                break;
                
            default:
                sender.sendMessage(PREFIX + ChatColor.RED + "Type invalide. Utilisez: items, mobs, all");
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "=== KStacker v" + plugin.getDescription().getVersion() + " ===");
        sender.sendMessage(ChatColor.YELLOW + "/kstacker reload" + ChatColor.GRAY + " - Recharge la configuration");
        sender.sendMessage(ChatColor.YELLOW + "/kstacker stats" + ChatColor.GRAY + " - Affiche les statistiques");
        sender.sendMessage(ChatColor.YELLOW + "/kstacker debug" + ChatColor.GRAY + " - Toggle le mode debug");
        sender.sendMessage(ChatColor.YELLOW + "/kstacker clear <type>" + ChatColor.GRAY + " - Vide les registries");
        sender.sendMessage(ChatColor.YELLOW + "/kstacker help" + ChatColor.GRAY + " - Affiche cette aide");
    }

    private String getStatusColor(boolean enabled) {
        return enabled ? ChatColor.GREEN + "✓" : ChatColor.RED + "✗";
    }

    private String formatNumber(long number) {
        if (number >= 1_000_000_000) {
            return String.format("%.1fB", number / 1_000_000_000.0);
        } else if (number >= 1_000_000) {
            return String.format("%.1fM", number / 1_000_000.0);
        } else if (number >= 1_000) {
            return String.format("%.1fK", number / 1_000.0);
        }
        return String.valueOf(number);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("kstacker.admin")) {
            return new ArrayList<>();
        }
        
        if (args.length == 1) {
            List<String> completions = Arrays.asList("reload", "stats", "debug", "clear", "help");
            return filterStartsWith(completions, args[0]);
        }
        
        if (args.length == 2 && args[0].equalsIgnoreCase("clear")) {
            List<String> completions = Arrays.asList("items", "mobs", "all");
            return filterStartsWith(completions, args[1]);
        }
        
        return new ArrayList<>();
    }

    private List<String> filterStartsWith(List<String> options, String prefix) {
        List<String> result = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase().startsWith(prefix.toLowerCase())) {
                result.add(option);
            }
        }
        return result;
    }
}
