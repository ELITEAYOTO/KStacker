package me.krunsh.kstacker.item;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.FixedMetadataValue;

import de.tr7zw.changeme.nbtapi.NBTItem;
import me.krunsh.kstacker.KStacker;
import me.krunsh.kstacker.config.ConfigManager;
import me.krunsh.kstacker.registry.StackedItemRegistry;
import me.krunsh.kstacker.task.MergeWorkBudget;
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

    public enum InventoryTransferChannel {
        PLAYER,
        HOPPER
    }

    public static final class InventoryTransferResult {
        private final long before;
        private final long inserted;
        private final long remaining;
        private final boolean failure;

        private InventoryTransferResult(long before,
                                        long inserted,
                                        long remaining,
                                        boolean failure) {
            this.before = before;
            this.inserted = inserted;
            this.remaining = remaining;
            this.failure = failure;
        }

        public long getBefore() { return before; }
        public long getInserted() { return inserted; }
        public long getRemaining() { return remaining; }
        public boolean changed() { return inserted > 0L; }
        public boolean failed() { return failure; }
        public boolean completed() { return changed() && remaining == 0L; }
    }

    /**
     * Unique already-existing representative participating in a direct-drop
     * transaction. Both ItemStacks are fully built before any mutation.
     */
    private static final class DirectUpdate {
        final Item item;
        final long before;
        final long after;

        ItemStack beforeStack;
        ItemStack afterStack;

        DirectUpdate(Item item,
                     long before,
                     long after) {
            this.item = item;
            this.before = before;
            this.after = after;
        }
    }

    private final KStacker plugin;
    private final ConfigManager config;
    private final StackedItemRegistry registry;
    private final ItemMergeLogic mergeLogic;
    private final DisplayNameBuilder displayBuilder;

    private final MergeWorkBudget mergeWorkBudget = new MergeWorkBudget();

    // Direct-drop diagnostics. The direct path executes on the server thread,
    // so simple longs avoid unnecessary atomic operations on this hot path.
    private long directDropsAbsorbed = 0L;
    private long directItemsAbsorbed = 0L;
    private long directEntitySpawnsAvoided = 0L;

    // Transactions de ramassage. Le serveur les appelle sur le main thread;
    // le Set empeche surtout une reentree provoquee par un autre listener.
    private final Set<UUID> inventoryTransfersInProgress = new HashSet<>();
    private long playerInventoryTransfers = 0L;
    private long playerItemsTransferred = 0L;
    private long hopperInventoryTransfers = 0L;
    private long hopperItemsTransferred = 0L;
    private long partialInventoryTransfers = 0L;
    private long inventoryTransferRollbacks = 0L;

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
        if (!config.isItemStackingEnabled()) return MergeResult.NONE;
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
        Collection<Item> nearbyItems = registry.getItemsInBox(
                location.getWorld(),
                location.getX(),
                location.getY(),
                location.getZ(),
                radius);
        Item target = null;
        long maximum = getStackLimit(itemStack);

        for (Item candidate : nearbyItems) {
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

    /**
     * Fast-path KHopeSpigot pour un drop simple sans EntityItem.
     *
     * Contrat:
     * - true  = la quantite complete a ete absorbee par des representants
     *           KStacker deja existants;
     * - false = aucune mutation n'est conservee et KHope peut executer son
     *           fallback EntityItem normal.
     *
     * Aucun representant n'est cree ici. Une cible unique doit pouvoir absorber
     * toute la quantite; sinon la methode retourne false AVANT toute mutation.
     */
    public boolean tryDirectDrop(World world,
                                 int x,
                                 int y,
                                 int z,
                                 Material material,
                                 short data,
                                 int amount) {
        if (world == null
                || !DirectDropCapacity.isSupportedMaterial(material)
                || amount <= 0) {
            return false;
        }
        if (!config.isItemStackingEnabled() || !config.isItemDirectDropEnabled()) {
            return false;
        }

        Location sourceLocation = new Location(
                world,
                x + 0.5D,
                y + 0.5D,
                z + 0.5D);

        if (!plugin.isStackingAllowed(sourceLocation)) {
            return false;
        }

        if (!mergeLogic.canStackSimple(material, data)) {
            return false;
        }

        long maximum = config.getItemMaxStackSize(material, data, null);

        Collection<Item> nearby = registry.getItemsInBox(
                world,
                sourceLocation.getX(),
                sourceLocation.getY(),
                sourceLocation.getZ(),
                config.getItemDirectDropMergeRadius());

        if (nearby.isEmpty()) {
            return false;
        }

        DirectUpdate update = null;

        // Phase 1: selection d'une cible unique. Le registre/capacite est
        // verifie avant l'inspection NMS pour reduire encore le hot path.
        try {
            for (Item candidate : nearby) {
                if (!isUsable(candidate)
                        || candidate.hasMetadata(META_MERGE_SOURCE)) {
                    continue;
                }

                // getItemsInBox ne contient que des representants indexes.
                // On exige quand meme une quantite runtime valide afin que le
                // direct-path ne cree jamais implicitement un nouveau stack.
                long before = registry.get(candidate.getUniqueId());
                long after = DirectDropCapacity.afterIfFullyAbsorbed(
                        before,
                        amount,
                        maximum);
                if (after < 0L) {
                    continue;
                }

                if (!mergeLogic.isSimpleIdentity(
                        candidate,
                        material,
                        data)) {
                    continue;
                }

                update = new DirectUpdate(
                        candidate,
                        before,
                        after);
                break;
            }
        } catch (Throwable failure) {
            plugin.getLogger().warning(
                    "[Items] Direct-drop planification impossible: "
                    + failure.getClass().getSimpleName()
                    + ": "
                    + failure.getMessage());
            return false;
        }

        if (update == null) {
            return false;
        }

        // Phase 2: revalidation puis preparation du seul ItemStack/NBT qui sera
        // touche. Une erreur ici autorise encore le fallback normal.
        try {
            if (!isUsable(update.item)
                    || update.item.hasMetadata(META_MERGE_SOURCE)
                    || registry.get(update.item.getUniqueId()) != update.before
                    || !mergeLogic.isSimpleIdentity(
                            update.item,
                            material,
                            data)) {
                return false;
            }

            ItemStack currentStack = update.item.getItemStack();
            update.beforeStack = currentStack.clone();
            update.afterStack = createRepresentativeStack(
                    update.beforeStack,
                    update.after);
        } catch (Throwable failure) {
            plugin.getLogger().warning(
                    "[Items] Direct-drop preparation impossible: "
                    + failure.getClass().getSimpleName()
                    + ": "
                    + failure.getMessage());
            return false;
        }

        // Phase 3: commit d'une cible. Le miroir NBT physique est ecrit avant
        // le registre runtime; aucun observateur concurrent n'existe sur le
        // thread serveur entre ces deux operations.
        try {
            update.item.setItemStack(update.afterStack);
            registry.set(update.item.getUniqueId(), update.after);
        } catch (Throwable failure) {
            boolean rollbackOk = rollbackDirectUpdate(update);

            if (!rollbackOk) {
                // Ne surtout pas demander a KHope de recreer le drop apres un
                // rollback incomplet: cela pourrait dupliquer une partie deja
                // appliquee. Le fast-path sera considere comme ayant consomme
                // cet appel; l'erreur severe doit ensuite etre diagnostiquee.
                plugin.getLogger().severe(
                        "[Items] Direct-drop rollback incomplet; "
                        + "fallback supprime pour eviter une duplication. Cause: "
                        + failure.getClass().getSimpleName()
                        + ": "
                        + failure.getMessage());
                return true;
            }

            plugin.getLogger().warning(
                    "[Items] Direct-drop annule proprement; fallback normal autorise. Cause: "
                    + failure.getClass().getSimpleName()
                    + ": "
                    + failure.getMessage());
            return false;
        }

        // L'affichage n'appartient pas a la transaction de quantite. Une erreur
        // de nom ne doit jamais recreer le drop et donc dupliquer les items.
        try {
            updateDisplayName(update.item, update.after);
        } catch (Throwable failure) {
            plugin.debug(
                    "[Items] Direct-drop display refresh ignore: "
                    + failure.getMessage());
        }

        directDropsAbsorbed++;
        directItemsAbsorbed += amount;
        directEntitySpawnsAvoided++;

        return true;
    }

    /**
     * Construit en memoire le nouvel ItemStack representant, sans toucher
     * l'entite ni le registry.
     */
    private ItemStack createRepresentativeStack(ItemStack source, long total) {
        ItemStack representative = source.clone();
        representative.setAmount(1);

        NBTItem nbt = new NBTItem(representative);
        nbt.setLong(NBT_AMOUNT, total);

        ItemStack result = nbt.getItem();
        result.setAmount(1);
        return result;
    }

    /**
     * Restaure l'unique representant potentiellement touche par le commit.
     */
    private boolean rollbackDirectUpdate(DirectUpdate update) {
        if (!isUsable(update.item) || update.beforeStack == null) {
            return false;
        }

        try {
            update.item.setItemStack(update.beforeStack);
            registry.set(update.item.getUniqueId(), update.before);

            try {
                updateDisplayName(update.item, update.before);
            } catch (Throwable ignored) {
                // Quantite/NBT sont deja restaures.
            }
            return true;

        } catch (Throwable rollbackFailure) {
            plugin.getLogger().severe(
                    "[Items] Echec rollback direct-drop pour "
                    + update.item.getUniqueId()
                    + ": "
                    + rollbackFailure.getClass().getSimpleName()
                    + ": "
                    + rollbackFailure.getMessage());
            return false;
        }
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
                targetBefore, sourceBefore, getStackLimit(target.getItemStack()));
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

        mergeWorkBudget.recordMerge();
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

    /**
     * Transfere un stack logique vers un inventaire comme une transaction.
     *
     * Invariant de conservation:
     *   quantite avant = quantite inseree + quantite restant au sol.
     *
     * L'inventaire est planifie sur snapshot. Il est restaure si la quantite
     * au sol ne peut pas etre mise a jour exactement. Le meme representant ne
     * peut pas entrer deux fois dans cette methode simultanement.
     */
    public InventoryTransferResult transferToInventory(
            Item item,
            Inventory inventory,
            int usableSlots,
            InventoryTransferChannel channel) {
        if (!isUsable(item) || inventory == null || usableSlots <= 0) {
            return new InventoryTransferResult(0L, 0L, 0L, false);
        }

        UUID itemId = item.getUniqueId();
        if (!inventoryTransfersInProgress.add(itemId)) {
            plugin.getLogger().warning(
                    "[Items] Ramassage concurrent bloque pour " + itemId);
            return new InventoryTransferResult(0L, 0L, 0L, true);
        }

        try {
            // Assure une source de verite runtime avant le snapshot.
            registerNewStack(item);
            long before = getStackAmount(item);
            if (before <= 0L) {
                return new InventoryTransferResult(before, 0L, before, true);
            }

            ItemStack template = createInventoryTemplate(item);
            if (template == null || template.getType() == Material.AIR) {
                return new InventoryTransferResult(before, 0L, before, true);
            }

            int slotCount = Math.min(usableSlots, inventory.getSize());
            ItemStack[] snapshot = new ItemStack[slotCount];
            for (int slot = 0; slot < slotCount; slot++) {
                ItemStack existing = inventory.getItem(slot);
                snapshot[slot] = existing == null ? null : existing.clone();
            }

            InventoryTransferPlan plan;
            try {
                plan = InventoryTransferPlan.create(
                        snapshot,
                        template,
                        before,
                        new InventoryTransferPlan.Similarity() {
                            @Override
                            public boolean canStack(ItemStack existing,
                                                    ItemStack expected) {
                                return existing != null
                                        && expected != null
                                        && existing.getType() == expected.getType()
                                        && existing.getDurability()
                                        == expected.getDurability()
                                        && mergeLogic.canMerge(existing, expected);
                            }
                        });
            } catch (Throwable planningFailure) {
                plugin.getLogger().warning(
                        "[Items] Plan de ramassage impossible pour "
                        + itemId + ": " + planningFailure.getMessage());
                return new InventoryTransferResult(before, 0L, before, true);
            }

            if (plan.getInserted() <= 0L) {
                return new InventoryTransferResult(
                        before,
                        0L,
                        before,
                        false);
            }

            try {
                plan.apply(inventory);
                if (!plan.matchesAppliedState(inventory)) {
                    throw new IllegalStateException(
                            "inventaire different du plan apres application");
                }
            } catch (Throwable inventoryFailure) {
                inventoryTransferRollbacks++;
                restoreInventoryPlan(plan, inventory, itemId);
                plugin.getLogger().warning(
                        "[Items] Ramassage annule avant commit pour "
                        + itemId + ": " + inventoryFailure.getMessage());
                return new InventoryTransferResult(before, 0L, before, true);
            }

            if (!commitInventoryTransfer(
                    item,
                    before,
                    plan.getRemaining())) {
                inventoryTransferRollbacks++;
                restoreInventoryPlan(plan, inventory, itemId);
                plugin.getLogger().warning(
                        "[Items] Ramassage restaure: le stack au sol a change "
                        + "pendant la transaction " + itemId);
                return new InventoryTransferResult(before, 0L, before, true);
            }

            recordInventoryTransfer(
                    channel,
                    plan.getInserted(),
                    plan.getRemaining() > 0L);

            return new InventoryTransferResult(
                    before,
                    plan.getInserted(),
                    plan.getRemaining(),
                    false);
        } finally {
            inventoryTransfersInProgress.remove(itemId);
        }
    }

    /** Commit du seul compteur au sol; rollback interne si l'ecriture echoue. */
    private boolean commitInventoryTransfer(Item item,
                                            long expectedBefore,
                                            long remaining) {
        if (!isUsable(item)
                || expectedBefore <= 0L
                || remaining < 0L
                || remaining >= expectedBefore
                || registry.get(item.getUniqueId()) != expectedBefore) {
            return false;
        }

        if (remaining == 0L) {
            registry.remove(item.getUniqueId());
            item.remove();
            return true;
        }

        ItemStack beforeStack = item.getItemStack().clone();
        if (applyLogicalAmount(item, remaining)) {
            return true;
        }

        // applyLogicalAmount peut avoir echoue apres une mutation partielle.
        // Restaurer explicitement les trois miroirs avant de rendre false.
        try {
            item.setItemStack(beforeStack);
            registry.set(item, expectedBefore);
            item.setMetadata(META_STACKED,
                    new FixedMetadataValue(plugin, true));
            updateDisplayName(item, expectedBefore);
        } catch (Throwable rollbackFailure) {
            plugin.getLogger().severe(
                    "[Items] Echec rollback du stack au sol "
                    + item.getUniqueId() + ": "
                    + rollbackFailure.getClass().getSimpleName() + ": "
                    + rollbackFailure.getMessage());
        }
        return false;
    }

    private void restoreInventoryPlan(InventoryTransferPlan plan,
                                      Inventory inventory,
                                      UUID itemId) {
        try {
            plan.restore(inventory);
        } catch (Throwable rollbackFailure) {
            plugin.getLogger().severe(
                    "[Items] Echec restauration inventaire pour "
                    + itemId + ": "
                    + rollbackFailure.getClass().getSimpleName() + ": "
                    + rollbackFailure.getMessage());
        }
    }

    private void recordInventoryTransfer(InventoryTransferChannel channel,
                                         long inserted,
                                         boolean partial) {
        if (channel == InventoryTransferChannel.HOPPER) {
            hopperInventoryTransfers++;
            hopperItemsTransferred += inserted;
        } else {
            playerInventoryTransfers++;
            playerItemsTransferred += inserted;
        }
        if (partial) partialInventoryTransfers++;
    }

    public void updateDisplayName(Item item, long amount) {
        String displayName = displayBuilder.buildItemDisplayName(item.getItemStack(), amount);
        item.setCustomName(displayName);
        item.setCustomNameVisible(true);
    }

    private boolean canMergeThisTick() {
        return mergeWorkBudget.hasCapacity(config.getMaxMergesPerTick());
    }

    public void beginTick() {
        mergeWorkBudget.beginTick();
    }

    public void loadFromChunk(Item item) {
        restoreFromChunk(item);
    }

    /** Lit le NBT une seule fois et indique si un stack a réellement été restauré. */
    public boolean restoreFromChunk(Item item) {
        if (!isUsable(item)) return false;
        long persisted = getStackAmountFromNBT(item.getItemStack());
        if (persisted > 0) {
            if (!applyLogicalAmount(item, persisted)) {
                return false;
            }
            plugin.debug("[Items] Recharge depuis chunk: " + item.getItemStack().getType()
                    + " total=" + persisted);
            return true;
        }
        return false;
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

    public long getDirectDropsAbsorbed() {
        return directDropsAbsorbed;
    }

    public long getDirectItemsAbsorbed() {
        return directItemsAbsorbed;
    }

    public long getDirectEntitySpawnsAvoided() {
        return directEntitySpawnsAvoided;
    }

    public long getPlayerInventoryTransfers() {
        return playerInventoryTransfers;
    }

    public long getPlayerItemsTransferred() {
        return playerItemsTransferred;
    }

    public long getHopperInventoryTransfers() {
        return hopperInventoryTransfers;
    }

    public long getHopperItemsTransferred() {
        return hopperItemsTransferred;
    }

    public long getPartialInventoryTransfers() {
        return partialInventoryTransfers;
    }

    public long getInventoryTransferRollbacks() {
        return inventoryTransferRollbacks;
    }

    public ItemMergeLogic getMergeLogic() {
        return mergeLogic;
    }

    /** Fusionne les voisins sans jamais revoir une source deja consommee. */
    public void mergeNearbyIntoTarget(Item target) {
        if (!isUsable(target)) return;
        registerNewStack(target);
        long maximum = getStackLimit(target.getItemStack());
        if (getStackAmount(target) >= maximum) return;

        int radius = config.getItemMergeRadius();
        Location targetLocation = target.getLocation();
        Collection<Item> nearby = registry.getItemsInBox(
                targetLocation.getWorld(),
                targetLocation.getX(),
                targetLocation.getY(),
                targetLocation.getZ(),
                radius);
        for (Item candidate : nearby) {
            if (getStackAmount(target) >= maximum || !canMergeThisTick()) break;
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

    private long getStackLimit(ItemStack itemStack) {
        if (itemStack == null) return config.getItemMaxStackSize();
        String citId = null;
        if (config.hasCustomItemStackSizes()
                && config.isCitEnabled()
                && config.getCitNbtTag() != null
                && !config.getCitNbtTag().isEmpty()) {
            try {
                NBTItem nbt = new NBTItem(itemStack);
                if (nbt.hasKey(config.getCitNbtTag())) {
                    citId = nbt.getString(config.getCitNbtTag());
                }
            } catch (Throwable failure) {
                plugin.debug("[Items] Lecture limite CIT impossible: "
                        + failure.getMessage());
            }
        }
        return config.getItemMaxStackSize(
                itemStack.getType(),
                itemStack.getDurability(),
                citId);
    }
}
