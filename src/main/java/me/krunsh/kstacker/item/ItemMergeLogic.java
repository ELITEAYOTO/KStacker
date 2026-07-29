package me.krunsh.kstacker.item;

import de.tr7zw.changeme.nbtapi.NBTItem;
import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Logique de merge pour les items
 * Détermine si deux items peuvent être stackés ensemble
 */
public class ItemMergeLogic {

    private final KStacker plugin;
    private final ConfigManager config;
    
    // Tags NBT à ignorer lors de la comparaison
    private static final Set<String> IGNORED_NBT_TAGS = new HashSet<>();
    static {
        IGNORED_NBT_TAGS.add("kstacker-amount");
        IGNORED_NBT_TAGS.add("Slot");
    }

    public ItemMergeLogic(KStacker plugin) {
        this.plugin = plugin;
        this.config = plugin.getConfigManager();
    }

    /**
     * Vérifie si un item peut être stacké (non blacklisté)
     */
    public boolean canStack(ItemStack item) {
        if (item == null || item.getType() == Material.AIR) {
            return false;
        }
        
        Material mat = item.getType();

        // Un spawner KSpawner porte une identite unitaire. Meme si ses tags
        // custom sont temporairement incomplets, il ne doit jamais etre fusionne.
        if (mat == Material.MOB_SPAWNER) {
            return false;
        }
        
        // 1. Blacklist de materials
        if (config.isItemBlacklisted(mat)) {
            return false;
        }

        // Détection CIT (sparrowmc-item) : les items CIT identifiés par NBT
        // doivent toujours pouvoir se stacker entre eux, peu importe leur
        // durability/enchant/meta (le tag NBT est la source de vérité).
        boolean isCitItem = hasCitTag(item);

        // 2. Auto-blacklist: items avec durabilité (outils, armures)
        if (!isCitItem && config.isAutoBlacklistDurability() && mat.getMaxDurability() > 0) {
            return false;
        }
        
        // 3. Auto-blacklist: items enchantés
        if (!isCitItem && config.isAutoBlacklistEnchanted() && !item.getEnchantments().isEmpty()) {
            return false;
        }
        
        // 4. Auto-blacklist: items avec meta custom
        if (!isCitItem && config.isAutoBlacklistCustomMeta() && hasCustomMeta(item)) {
            return false;
        }
        
        // 5. Blacklist NBT
        try {
            NBTItem nbtItem = new NBTItem(item);
            for (String blacklistedTag : config.getItemNbtBlacklist()) {
                if (nbtItem.hasKey(blacklistedTag)) {
                    return false;
                }
            }
        } catch (Exception ignored) {}
        
        return true;
    }

    /**
     * Vrai si l'item porte la clé NBT CIT configurée (par défaut sparrowmc-item).
     */
    private boolean hasCitTag(ItemStack item) {
        if (!config.isCitEnabled()) return false;
        String tag = config.getCitNbtTag();
        if (tag == null || tag.isEmpty()) return false;
        try {
            NBTItem nbtItem = new NBTItem(item);
            return nbtItem.hasKey(tag);
        } catch (Exception ignored) {
            return false;
        }
    }

    /**
     * Vérifie si deux items peuvent être mergés ensemble
     */
    public boolean canMerge(ItemStack a, ItemStack b) {
        if (a == null || b == null) return false;
        
        boolean nbtMatch = compareIdentity(a, b);
        plugin.debug("[Merge] NBT match: " + nbtMatch + " pour " + a.getType());
        return nbtMatch;
    }

    /**
     * Compare les NBT de deux items (strict)
     */
    private boolean compareIdentity(ItemStack a, ItemStack b) {
        try {
            NBTItem nbtA = new NBTItem(a);
            NBTItem nbtB = new NBTItem(b);
            Map<String, String> identityA = getRelevantValues(nbtA);
            Map<String, String> identityB = getRelevantValues(nbtB);
            plugin.debug("[NBT] Item A identity: " + identityA);
            plugin.debug("[NBT] Item B identity: " + identityB);
            return ItemMergeIdentity.compatible(a.getType().name(), a.getDurability(), identityA,
                    b.getType().name(), b.getDurability(), identityB);
            
        } catch (Exception e) {
            // En cas d'erreur, fallback sur isSimilar
            plugin.debug("[Items] Fallback isSimilar pour comparaison NBT: " + e.getMessage());
            return a.isSimilar(b);
        }
    }

    /**
     * Obtient les clés NBT pertinentes (excluant les tags ignorés)
     */
    private Map<String, String> getRelevantValues(NBTItem nbtItem) {
        Map<String, String> relevant = new LinkedHashMap<>();
        for (String key : nbtItem.getKeys()) {
            if (!IGNORED_NBT_TAGS.contains(key)) {
                Object value = nbtItem.getObject(key, Object.class);
                relevant.put(key, String.valueOf(value));
            }
        }
        return relevant;
    }

    /**
     * Vérifie si un item a un meta custom (lore ou display name)
     */
    private boolean hasCustomMeta(ItemStack item) {
        if (!item.hasItemMeta()) return false;
        
        ItemMeta meta = item.getItemMeta();
        
        // Display name custom
        if (meta.hasDisplayName()) {
            return true;
        }
        
        // Lore custom
        if (meta.hasLore() && !meta.getLore().isEmpty()) {
            return true;
        }
        
        return false;
    }
}
