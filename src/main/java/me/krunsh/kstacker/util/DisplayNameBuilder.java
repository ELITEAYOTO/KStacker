package me.krunsh.kstacker.util;

import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;

import de.tr7zw.changeme.nbtapi.NBTItem;
import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;

/**
 * Construit les display names pour items et mobs stackés
 */
public class DisplayNameBuilder {

    private final ConfigManager config;

    public DisplayNameBuilder(KStacker plugin) {
        this.config = plugin.getConfigManager();
    }

    /**
     * Construit le display name d'un item stacké
     */
    public String buildItemDisplayName(ItemStack item, long amount) {
        String format = config.getItemDisplayFormat();
        
        // Déterminer le nom de l'item
        String itemName = getItemName(item);
        
        // Remplacer les placeholders
        String display = format
            .replace("{item}", itemName)
            .replace("{amount}", String.valueOf(amount))
            .replace("{amount_formatted}", formatNumber(amount));
        
        return display;
    }

    /**
     * Construit le display name d'un mob stacké
     */
    public String buildMobDisplayName(EntityType type, int count) {
        String format = config.getMobDisplayFormat();
        
        // Nom du mob formaté
        String mobName = formatMobName(type);
        
        // Remplacer les placeholders
        String display = format
            .replace("{mob}", mobName)
            .replace("{count}", String.valueOf(count));
        
        return display;
    }

    /**
     * Obtient le nom d'un item (avec support CIT et noms de blocs custom)
     */
    private String getItemName(ItemStack item) {
        // 1. Vérifier CIT (items avec NBT sparrowmc-item)
        if (config.isCitEnabled()) {
            try {
                NBTItem nbtItem = new NBTItem(item);
                String citTag = config.getCitNbtTag();
                
                if (nbtItem.hasKey(citTag)) {
                    String citId = nbtItem.getString(citTag);
                    String citName = config.getCitName(citId);
                    
                    if (citName != null) {
                        return citName;
                    }
                }
            } catch (Exception ignored) {}
        }
        
        // 2. Vérifier les noms de blocs personnalisés (MATERIAL:DATA)
        String customBlockName = config.getCustomBlockName(item.getType(), item.getDurability());
        if (customBlockName != null) {
            return customBlockName;
        }
        
        // 3. Utiliser le display name si présent
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        }
        
        // 4. Fallback: nom du Material formaté
        return formatMaterialName(item.getType().name());
    }

    /**
     * Formate le nom d'un Material (DIAMOND_SWORD -> Diamond Sword)
     */
    private String formatMaterialName(String materialName) {
        StringBuilder result = new StringBuilder();
        String[] parts = materialName.toLowerCase().split("_");
        
        for (String part : parts) {
            if (part.length() > 0) {
                result.append(Character.toUpperCase(part.charAt(0)));
                result.append(part.substring(1));
                result.append(" ");
            }
        }
        
        return result.toString().trim();
    }

    /**
     * Formate le nom d'un type de mob
     */
    private String formatMobName(EntityType type) {
        return formatMaterialName(type.name());
    }

    /**
     * Formate un nombre (1234567 -> 1.2M)
     */
    public String formatNumber(long number) {
        if (number < 1000) {
            return String.valueOf(number);
        } else if (number < 1_000_000) {
            double val = number / 1000.0;
            return String.format("%.1fk", val);
        } else if (number < 1_000_000_000) {
            double val = number / 1_000_000.0;
            return String.format("%.1fM", val);
        } else {
            double val = number / 1_000_000_000.0;
            return String.format("%.1fB", val);
        }
    }
}
