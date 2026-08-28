package me.krunsh.kstacker.item;

import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * Plan immuable d'un transfert de quantite logique vers un inventaire.
 *
 * Le plan est construit sur une copie des slots. Aucun inventaire n'est touche
 * pendant le calcul. L'appelant peut ensuite appliquer le plan, verifier le
 * resultat et restaurer exactement l'etat initial si le commit du stack au sol
 * echoue.
 */
public final class InventoryTransferPlan {

    public interface Similarity {
        boolean canStack(ItemStack existing, ItemStack template);
    }

    private final ItemStack[] before;
    private final ItemStack[] after;
    private final boolean[] changed;
    private final long requested;
    private final long inserted;
    private final long remaining;

    private InventoryTransferPlan(ItemStack[] before,
                                  ItemStack[] after,
                                  boolean[] changed,
                                  long requested,
                                  long inserted) {
        this.before = before;
        this.after = after;
        this.changed = changed;
        this.requested = requested;
        this.inserted = inserted;
        this.remaining = LogicalItemQuantity.remainingAfterTransfer(
                requested,
                inserted);
    }

    /**
     * Prepare un transfert sans muter les ItemStacks fournis.
     */
    public static InventoryTransferPlan create(ItemStack[] snapshot,
                                               ItemStack template,
                                               long requested,
                                               Similarity similarity) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot");
        }
        if (template == null || template.getType() == Material.AIR) {
            throw new IllegalArgumentException("template");
        }
        if (similarity == null) {
            throw new IllegalArgumentException("similarity");
        }

        ItemStack[] before = cloneContents(snapshot);
        ItemStack[] after = cloneContents(snapshot);
        boolean[] changed = new boolean[snapshot.length];

        long safeRequested = Math.max(0L, requested);
        long remaining = safeRequested;
        int maximum = template.getMaxStackSize();
        if (maximum <= 0) maximum = 64;

        // Remplir d'abord les piles compatibles deja presentes.
        for (int slot = 0; slot < after.length && remaining > 0L; slot++) {
            ItemStack current = after[slot];
            if (isEmpty(current) || !similarity.canStack(current, template)) {
                continue;
            }

            int currentAmount = Math.max(0, current.getAmount());
            int capacity = maximum - currentAmount;
            if (capacity <= 0) continue;

            int moved = (int) Math.min(remaining, (long) capacity);
            current.setAmount(currentAmount + moved);
            remaining -= moved;
            changed[slot] = moved > 0;
        }

        // Puis utiliser les slots vides, sans jamais creer de pile oversized.
        for (int slot = 0; slot < after.length && remaining > 0L; slot++) {
            if (!isEmpty(after[slot])) continue;

            int moved = (int) Math.min(remaining, (long) maximum);
            ItemStack created = template.clone();
            created.setAmount(moved);
            after[slot] = created;
            remaining -= moved;
            changed[slot] = moved > 0;
        }

        return new InventoryTransferPlan(
                before,
                after,
                changed,
                safeRequested,
                safeRequested - remaining);
    }

    /** Applique uniquement les slots modifies par le plan. */
    public void apply(Inventory inventory) {
        requireCompatibleInventory(inventory);
        for (int slot = 0; slot < changed.length; slot++) {
            if (changed[slot]) {
                inventory.setItem(slot, cloneOrNull(after[slot]));
            }
        }
    }

    /** Restaure uniquement les slots que le plan a pu modifier. */
    public void restore(Inventory inventory) {
        requireCompatibleInventory(inventory);
        for (int slot = 0; slot < changed.length; slot++) {
            if (changed[slot]) {
                inventory.setItem(slot, cloneOrNull(before[slot]));
            }
        }
    }

    /** Verifie que chaque slot modifie contient exactement le resultat prevu. */
    public boolean matchesAppliedState(Inventory inventory) {
        if (inventory == null || inventory.getSize() < changed.length) {
            return false;
        }
        for (int slot = 0; slot < changed.length; slot++) {
            if (changed[slot]
                    && !sameStack(inventory.getItem(slot), after[slot])) {
                return false;
            }
        }
        return true;
    }

    public long getRequested() {
        return requested;
    }

    public long getInserted() {
        return inserted;
    }

    public long getRemaining() {
        return remaining;
    }

    /** Copie defensive du resultat, utile aux tests et aux plans successifs. */
    public ItemStack[] getAfterSnapshot() {
        return cloneContents(after);
    }

    private void requireCompatibleInventory(Inventory inventory) {
        if (inventory == null || inventory.getSize() < changed.length) {
            throw new IllegalArgumentException("inventory too small");
        }
    }

    private static ItemStack[] cloneContents(ItemStack[] contents) {
        ItemStack[] clone = new ItemStack[contents.length];
        for (int slot = 0; slot < contents.length; slot++) {
            clone[slot] = cloneOrNull(contents[slot]);
        }
        return clone;
    }

    private static ItemStack cloneOrNull(ItemStack item) {
        return isEmpty(item) ? null : item.clone();
    }

    private static boolean isEmpty(ItemStack item) {
        return item == null || item.getType() == Material.AIR;
    }

    private static boolean sameStack(ItemStack actual, ItemStack expected) {
        if (isEmpty(actual) && isEmpty(expected)) return true;
        if (isEmpty(actual) || isEmpty(expected)) return false;
        return actual.getAmount() == expected.getAmount()
                && actual.isSimilar(expected);
    }
}
