package me.krunsh.kstacker.item;

import java.util.Collection;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;

import de.tr7zw.changeme.nbtapi.NBTItem;
import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;
import me.krunsh.kstacker.registry.StackedItemRegistry;
import me.krunsh.kstacker.util.DisplayNameBuilder;

/**
 * Service de stacking d'items.
 *
 * Convention unique : le registre contient la quantite logique TOTALE, item
 * representant inclus. Le NBT en est le miroir persistant. L'ItemStack porte
 * physiquement amount=1 tant qu'il represente un stack au sol.
 */
public class ItemStackService {

    public static final String NBT_AMOUNT = "kstacker-amount";
    public static final String META_STACKED = "kstacker-item";
    private static final String META_MERGE_SOURCE = "kstacker-merge-source";

    public enum MergeResult {
        NONE(false, false),
        PARTIAL(true, false),
        SOURCE_CONSUMED(true, true);

        private final boolean changed;
        private final boolean sourceConsumed;

        MergeResult(boolean changed, boolean sourceConsumed) {
            this.changed = changed;
            this.sourceConsumed = sourceConsumed;
        }

        public boolean changed() { return changed; }
        public boolean sourceConsumed() { return sourceConsumed; }
    }

    private final KStacker plugin;
    private final ConfigManager config;
    private final StackedItemRegistry registry;
    private final ItemMergeLogic mergeLogic;
    private final DisplayNameBuilder displayBuilder;

    private int mergesThisTick = 0;
    private long lastTickTime = 0;

    public ItemStackService(KStacker plugin) {
        this.plugin = plugin;
        this.config = plugin.getConfigManager();
        this.registry = plugin.getItemRegistry();
        this.mergeLogic = new ItemMergeLogic(plugin);
        this.displayBuilder = new DisplayNameBuilder(plugin);
    }

    /**
     * Tente de fusionner une nouvelle entite. La transaction consomme elle-meme
     * la source en cas de fusion complete; l'appelant ne doit jamais la supprimer.
     */
    public MergeResult tryStack(Item newItem) {
        if (!isUsable(newItem)) return MergeResult.NONE;

        ItemStack itemStack = newItem.getItemStack();
        Location location = newItem.getLocation();
        if (!mergeLogic.canStack(itemStack) || !plugin.isStackingAllowed(location)) {
            return MergeResult.NONE;
        }

        // Capture l'amount physique avant de normaliser le representant a 1.
        registerNewStack(newItem);
        if (!canMergeThisTick()) return MergeResult.NONE;

        int radius = config.getItemMergeRadius();
        Collection<Entity> nearbyEntities = newItem.getNearbyEntities(radius, radius, radius);
        Item target = null;
        long maximum = config.getItemMaxStackSize();

        for (Entity entity : nearbyEntities) {
            if (!(entity instanceof Item)) continue;
            Item candidate = (Item) entity;
            if (candidate.equals(newItem) || !isUsable(candidate)
                    || candidate.hasMetadata(META_MERGE_SOURCE)) continue;
            if (!mergeLogic.canStack(candidate.getItemStack())) continue;
            if (!mergeLogic.canMerge(newItem.getItemStack(), candidate.getItemStack())) continue;
            if (getStackAmount(candidate) >= maximum) continue;
            target = candidate;
            break;
        }

        if (target == null) return MergeResult.NONE;

        MergeResult result = mergeInto(newItem, target);
        if (result.changed() && getStackAmount(target) < maximum) {
            mergeNearbyIntoTarget(target);
        }
        return result;
    }

    /** Fusion atomique d'une source vers une cible. */
    private MergeResult mergeInto(Item source, Item target) {
        if (!isUsable(source) || !isUsable(target) || source.equals(target)
                || source.hasMetadata(META_MERGE_SOURCE)) {
            return MergeResult.NONE;
        }

        registerNewStack(source);
        registerNewStack(target);
        long sourceBefore = getStackAmount(source);
        long targetBefore = getStackAmount(target);
        LogicalItemQuantity.MergePlan plan = LogicalItemQuantity.planMerge(
                targetBefore, sourceBefore, config.getItemMaxStackSize());
        if (!plan.changed()) return MergeResult.NONE;

        source.setMetadata(META_MERGE_SOURCE, new FixedMetadataValue(plugin, true));
        if (!applyLogicalAmount(target, plan.getTargetAfter())) {
            source.removeMetadata(META_MERGE_SOURCE, plugin);
            return MergeResult.NONE;
        }

        if (plan.consumedSource()) {
            // Retirer la source AVANT toute cascade. L'ancien ordre la laissait
            // visible et elle etait additionnee une seconde fois (1+1 -> 3).
            registry.remove(source.getUniqueId());
            source.remove();
        } else {
            if (!applyLogicalAmount(source, plan.getSourceAfter())) {
                // Rollback cible si la persistance du surplus echoue.
                applyLogicalAmount(target, targetBefore);
                source.removeMetadata(META_MERGE_SOURCE, plugin);
                return MergeResult.NONE;
            }
            source.removeMetadata(META_MERGE_SOURCE, plugin);
        }

        mergesThisTick++;
        plugin.debug("[Items] Fusion logique: target " + targetBefore + " -> "
                + plan.getTargetAfter() + ", source " + sourceBefore + " -> "
                + plan.getSourceAfter());
        return plan.consumedSource() ? MergeResult.SOURCE_CONSUMED : MergeResult.PARTIAL;
    }

    /**
     * Enregistre une entite une seule fois. Un NBT valide signifie un stack
     * recharge; sinon l'amount physique initial devient le total logique.
     */
    public void registerNewStack(Item item) {
        if (!isUsable(item)) return;
        long existing = registry.get(item.getUniqueId());
        if (existing > 0) {
            normalizeRepresentative(item, existing);
            return;
        }

        ItemStack physical = item.getItemStack();
        long persisted = getStackAmountFromNBT(physical);
        long total = LogicalItemQuantity.initialTotal(physical.getAmount(), persisted);
        applyLogicalAmount(item, total);
        plugin.debug("[Items] Nouveau stack: " + physical.getType() + " total=" + total
                + " physical-before=" + physical.getAmount() + " persisted=" + persisted);
    }

    /** Source de verite runtime, puis miroir NBT, puis amount physique initial. */
    public long getStackAmount(Item item) {
        if (item == null) return 0L;
        long runtime = registry.get(item.getUniqueId());
        if (runtime > 0) return runtime;

        long persisted = getStackAmountFromNBT(item.getItemStack());
        if (persisted > 0 && isUsable(item)) {
            applyLogicalAmount(item, persisted);
            return persisted;
        }
        return Math.max(1L, (long) item.getItemStack().getAmount());
    }

    /** Ecrit ensemble representant physique, NBT, registre, metadata et affichage. */
    private boolean applyLogicalAmount(Item item, long total) {
        if (!isUsable(item) || total <= 0) return false;
        try {
            ItemStack representative = item.getItemStack().clone();
            representative.setAmount(1);
            NBTItem nbt = new NBTItem(representative);
            nbt.setLong(NBT_AMOUNT, total);
            item.setItemStack(nbt.getItem());
            registry.set(item, total);
            item.setMetadata(META_STACKED, new FixedMetadataValue(plugin, true));
            updateDisplayName(item, total);
            return true;
        } catch (Throwable failure) {
            plugin.getLogger().warning("[Items] Echec persistance quantite " + total + " pour "
                    + item.getUniqueId() + ": " + failure.getMessage());
            return false;
        }
    }

    private void normalizeRepresentative(Item item, long total) {
        if (item.getItemStack().getAmount() != 1
                || getStackAmountFromNBT(item.getItemStack()) != total) {
            applyLogicalAmount(item, total);
        } else {
            item.setMetadata(META_STACKED, new FixedMetadataValue(plugin, true));
            updateDisplayName(item, total);
        }
    }

    private long getStackAmountFromNBT(ItemStack itemStack) {
        if (itemStack == null) return 0L;
        try {
            NBTItem nbt = new NBTItem(itemStack);
            return nbt.hasKey(NBT_AMOUNT) ? nbt.getLong(NBT_AMOUNT) : 0L;
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    public boolean hasPersistentAmount(ItemStack itemStack) {
        return getStackAmountFromNBT(itemStack) > 0;
    }

    /** Retire uniquement le tag interne avant insertion dans un inventaire. */
    public ItemStack createInventoryTemplate(Item item) {
        if (item == null) return null;
        ItemStack result = item.getItemStack().clone();
        try {
            NBTItem nbt = new NBTItem(result);
            if (nbt.hasKey(NBT_AMOUNT)) nbt.removeKey(NBT_AMOUNT);
            result = nbt.getItem();
        } catch (Throwable failure) {
            plugin.debug("[Items] Impossible de retirer le NBT interne: " + failure.getMessage());
        }
        result.setAmount(1);
        return result;
    }

    public void updateDisplayName(Item item, long amount) {
        String displayName = displayBuilder.buildItemDisplayName(item.getItemStack(), amount);
        item.setCustomName(displayName);
        item.setCustomNameVisible(true);
    }

    private boolean canMergeThisTick() {
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastTickTime > 50) {
            mergesThisTick = 0;
            lastTickTime = currentTime;
        }
        return mergesThisTick < config.getMaxMergesPerTick();
    }

    public void loadFromChunk(Item item) {
        if (!isUsable(item)) return;
        long persisted = getStackAmountFromNBT(item.getItemStack());
        if (persisted > 0) {
            applyLogicalAmount(item, persisted);
            plugin.debug("[Items] Recharge depuis chunk: " + item.getItemStack().getType()
                    + " total=" + persisted);
        }
    }

    /** Force la synchronisation du miroir NBT avant unload/arret. */
    public void persist(Item item) {
        if (item == null) return;
        long total = registry.get(item.getUniqueId());
        if (total > 0) applyLogicalAmount(item, total);
    }

    public boolean isStacked(Item item) {
        return item != null && (registry.contains(item.getUniqueId())
                || item.hasMetadata(META_STACKED)
                || hasPersistentAmount(item.getItemStack()));
    }

    public void removeStack(Item item) {
        if (item == null) return;
        registry.remove(item.getUniqueId());
    }

    public void setVirtualAmount(Item item, long amount) {
        if (item == null || amount <= 0) {
            removeStack(item);
            return;
        }
        applyLogicalAmount(item, amount);
    }

    public ItemMergeLogic getMergeLogic() {
        return mergeLogic;
    }

    /** Fusionne les voisins sans jamais revoir une source deja consommee. */
    public void mergeNearbyIntoTarget(Item target) {
        if (!isUsable(target)) return;
        registerNewStack(target);
        long maximum = config.getItemMaxStackSize();
        if (getStackAmount(target) >= maximum) return;

        int radius = config.getItemMergeRadius();
        Collection<Entity> nearby = target.getNearbyEntities(radius, radius, radius);
        for (Entity entity : nearby) {
            if (getStackAmount(target) >= maximum || !canMergeThisTick()) break;
            if (!(entity instanceof Item)) continue;
            Item candidate = (Item) entity;
            if (candidate.equals(target) || !isUsable(candidate)
                    || candidate.hasMetadata(META_MERGE_SOURCE)) continue;
            if (!mergeLogic.canStack(candidate.getItemStack())) continue;
            if (!mergeLogic.canMerge(target.getItemStack(), candidate.getItemStack())) continue;
            MergeResult result = mergeInto(candidate, target);
            if (result == MergeResult.PARTIAL) break; // cible pleine, surplus conserve
        }
    }

    private static boolean isUsable(Item item) {
        return item != null && item.isValid() && !item.isDead();
    }
}
