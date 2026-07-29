package me.krunsh.kstacker.listener;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerPickupItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.item.ItemStackService;

/**
 * Listener pour le ramassage d'items
 * Gère la distribution de la quantité virtuelle dans l'inventaire
 */
public class ItemPickupListener implements Listener {

    private final KStacker plugin;
    private final ItemStackService itemService;

    public ItemPickupListener(KStacker plugin) {
        this.plugin = plugin;
        this.itemService = plugin.getItemStackService();
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerPickup(PlayerPickupItemEvent event) {
        Player player = event.getPlayer();
        Item itemEntity = event.getItem();
        
        // Vérifier si le joueur est en changement de monde (protection MvInventories)
        if (WorldChangeListener.isInWorldTransition(player)) {
            event.setCancelled(true);
            return;
        }
        
        // Vérifier si c'est un item stacké
        if (!itemService.isStacked(itemEntity)) {
            return; // Laisser le comportement vanilla
        }
        
        // Annuler l'événement pour gérer nous-mêmes
        event.setCancelled(true);
        
        // Obtenir la quantité virtuelle
        long stackAmount = itemService.getStackAmount(itemEntity);
        // Retire uniquement le tag interne KStacker. Tous les NBT/CIT/lore
        // fonctionnels restent strictement inchanges.
        ItemStack baseItem = itemService.createInventoryTemplate(itemEntity);
        
        plugin.debug("[Pickup] Après nettoyage NBT: " + baseItem.getType() + ", stackAmount=" + stackAmount);
        
        // Distribuer dans l'inventaire
        long remaining = distributeToInventory(player, baseItem, stackAmount);
        
        // Calculer combien a été ramassé
        long pickedUp = stackAmount - remaining;
        
        if (remaining <= 0) {
            // Commit atomique : une fois l'inventaire credite, l'entite ne doit
            // plus etre visible par un second joueur, un hopper ou un plugin.
            // Le delai historique de 2 ticks ouvrait une fenetre de double
            // consommation entre le compteur virtuel et l'amount physique.
            itemService.removeStack(itemEntity);
            itemEntity.remove();
            plugin.debug("[Items] Pickup complet: " + baseItem.getType() + " x" + stackAmount);
        } else if (pickedUp > 0) {
            // Inventaire partiellement rempli : mettre a jour ensemble registry,
            // NBT persistant et affichage. L'ancien code ne changeait que la RAM.
            itemService.setVirtualAmount(itemEntity, remaining);
            itemEntity.setPickupDelay(2);
            plugin.debug("[Items] Pickup partiel: ramassé " + pickedUp + ", reste " + remaining);
        }

        // Les effets cosmetiques arrivent apres le commit. Une erreur de son ne
        // peut ainsi jamais laisser au sol une entite deja creditee.
        if (pickedUp > 0) {
            float pitch = 1.0F + (float)(Math.random() - 0.5) * 0.4F;
            player.playSound(player.getLocation(), Sound.ITEM_PICKUP, 0.2F, pitch);
        }
    }

    /**
     * Distribue une quantité d'items dans l'inventaire du joueur
     * @return La quantité restante non distribuée
     */
    private long distributeToInventory(Player player, ItemStack baseItem, long amount) {
        Material mat = baseItem.getType();
        int maxStackSize = mat.getMaxStackSize();
        long remaining = amount;
        long totalAdded = 0;
        
        Inventory inv = player.getInventory();
        
        plugin.debug("[Pickup] Distribution: " + amount + "x " + mat + " (maxStack=" + maxStackSize + ")");
        plugin.debug("[Pickup] Inventaire avant: " + countItemInInventory(inv, baseItem) + "x " + mat);
        
        // Étape 1: Remplir les stacks existants partiels
        for (int slot = 0; slot < 36; slot++) { // Slots 0-35 = inventaire principal
            if (remaining <= 0) break;
            
            ItemStack slotItem = inv.getItem(slot);
            if (slotItem != null && canStack(slotItem, baseItem)) {
                int currentAmount = slotItem.getAmount();
                int spaceInSlot = maxStackSize - currentAmount;
                
                if (spaceInSlot > 0) {
                    int toAdd = (int) Math.min(remaining, spaceInSlot);
                    slotItem.setAmount(currentAmount + toAdd);
                    remaining -= toAdd;
                    totalAdded += toAdd;
                    plugin.debug("[Pickup] Slot " + slot + ": ajouté " + toAdd + " (était " + currentAmount + ", maintenant " + slotItem.getAmount() + ")");
                }
            }
        }
        
        // Étape 2: Utiliser les slots vides
        for (int slot = 0; slot < 36; slot++) {
            if (remaining <= 0) break;
            
            ItemStack slotItem = inv.getItem(slot);
            if (slotItem == null || slotItem.getType() == Material.AIR) {
                int toAdd = (int) Math.min(remaining, maxStackSize);
                ItemStack newStack = baseItem.clone();
                newStack.setAmount(toAdd);
                inv.setItem(slot, newStack);
                remaining -= toAdd;
                totalAdded += toAdd;
                plugin.debug("[Pickup] Slot " + slot + " (vide): créé stack de " + toAdd);
            }
        }
        
        plugin.debug("[Pickup] Distribution terminée: ajouté=" + totalAdded + ", reste=" + remaining);
        plugin.debug("[Pickup] Inventaire après: " + countItemInInventory(inv, baseItem) + "x " + mat);
        
        // Update l'inventaire pour le client
        player.updateInventory();
        
        return remaining;
    }
    
    /**
     * Compte le nombre total d'un item dans l'inventaire
     * Utilise une comparaison basique (type + durability) au lieu de isSimilar
     */
    private int countItemInInventory(Inventory inv, ItemStack itemToCount) {
        int count = 0;
        for (int slot = 0; slot < 36; slot++) {
            ItemStack slotItem = inv.getItem(slot);
            if (slotItem != null && canStack(slotItem, itemToCount)) {
                count += slotItem.getAmount();
            }
        }
        return count;
    }
    
    /**
     * Vérifie si deux items peuvent être stackés ensemble
     * Compare type, durability, enchantements ET les tags NBT custom (sparrowmc-item)
     */
    private boolean canStack(ItemStack a, ItemStack b) {
        if (a == null || b == null) return false;
        if (a.getType() != b.getType()) return false;
        if (a.getDurability() != b.getDurability()) return false;
        
        return itemService.getMergeLogic().canMerge(a, b);
    }
    
}
