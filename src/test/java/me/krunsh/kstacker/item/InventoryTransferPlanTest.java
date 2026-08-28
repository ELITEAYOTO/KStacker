package me.krunsh.kstacker.item;

import static org.junit.Assert.assertEquals;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.Test;

public class InventoryTransferPlanTest {

    private static final InventoryTransferPlan.Similarity VANILLA_IDENTITY =
            new InventoryTransferPlan.Similarity() {
                @Override
                public boolean canStack(ItemStack existing,
                                        ItemStack template) {
                    return existing != null
                            && template != null
                            && existing.getType() == template.getType()
                            && existing.getDurability() == template.getDurability();
                }
            };

    @Test
    public void threeThousandMelonsFillThirtySixSlotsAndKeepExactRemainder() {
        ItemStack[] emptyInventory = new ItemStack[36];

        InventoryTransferPlan plan = InventoryTransferPlan.create(
                emptyInventory,
                new ItemStack(Material.MELON, 1),
                3000L,
                VANILLA_IDENTITY);

        assertEquals(2304L, plan.getInserted());
        assertEquals(696L, plan.getRemaining());
        assertEquals(3000L, plan.getInserted() + plan.getRemaining());
        assertEquals(2304L, count(plan.getAfterSnapshot(), Material.MELON));
    }

    @Test
    public void onlySevenFreeSlotsNeverMakeTheGroundStackDisappear() {
        ItemStack[] inventory = new ItemStack[36];
        for (int slot = 0; slot < 29; slot++) {
            inventory[slot] = new ItemStack(Material.DIRT, 64);
        }

        InventoryTransferPlan plan = InventoryTransferPlan.create(
                inventory,
                new ItemStack(Material.MELON, 1),
                3000L,
                VANILLA_IDENTITY);

        assertEquals(448L, plan.getInserted());
        assertEquals(2552L, plan.getRemaining());
        assertEquals(3000L, plan.getInserted() + plan.getRemaining());
    }

    @Test
    public void threeGroundRepresentativesRespectOneSharedInventoryCapacity() {
        ItemStack[] inventory = new ItemStack[36];
        long inserted = 0L;
        long ground = 0L;

        for (int representative = 0; representative < 3; representative++) {
            InventoryTransferPlan plan = InventoryTransferPlan.create(
                    inventory,
                    new ItemStack(Material.MELON, 1),
                    1000L,
                    VANILLA_IDENTITY);
            inventory = plan.getAfterSnapshot();
            inserted += plan.getInserted();
            ground += plan.getRemaining();
        }

        assertEquals(2304L, inserted);
        assertEquals(696L, ground);
        assertEquals(3000L, inserted + ground);
        assertEquals(2304L, count(inventory, Material.MELON));
    }

    @Test
    public void sixtyFourStoneCanNeverBecomeOneHundredTwentyEight() {
        InventoryTransferPlan plan = InventoryTransferPlan.create(
                new ItemStack[36],
                new ItemStack(Material.STONE, 1),
                64L,
                VANILLA_IDENTITY);

        assertEquals(64L, plan.getInserted());
        assertEquals(0L, plan.getRemaining());
        assertEquals(64L, count(plan.getAfterSnapshot(), Material.STONE));
    }

    @Test
    public void partialStacksAreFilledBeforeAnEmptySlot() {
        ItemStack[] inventory = new ItemStack[36];
        inventory[0] = new ItemStack(Material.STONE, 10);
        inventory[1] = new ItemStack(Material.STONE, 63);

        InventoryTransferPlan plan = InventoryTransferPlan.create(
                inventory,
                new ItemStack(Material.STONE, 1),
                80L,
                VANILLA_IDENTITY);
        ItemStack[] after = plan.getAfterSnapshot();

        assertEquals(80L, plan.getInserted());
        assertEquals(0L, plan.getRemaining());
        assertEquals(64, after[0].getAmount());
        assertEquals(64, after[1].getAmount());
        assertEquals(25, after[2].getAmount());
    }

    @Test
    public void differentDurabilityNeverSharesAStack() {
        ItemStack[] inventory = new ItemStack[2];
        inventory[0] = new ItemStack(Material.STONE, 10, (short) 1);

        InventoryTransferPlan plan = InventoryTransferPlan.create(
                inventory,
                new ItemStack(Material.STONE, 1, (short) 0),
                20L,
                VANILLA_IDENTITY);
        ItemStack[] after = plan.getAfterSnapshot();

        assertEquals(10, after[0].getAmount());
        assertEquals(1, after[0].getDurability());
        assertEquals(20, after[1].getAmount());
        assertEquals(0, after[1].getDurability());
    }

    @Test
    public void fiveSlotHopperKeepsItsExactOverflowOnTheGround() {
        InventoryTransferPlan plan = InventoryTransferPlan.create(
                new ItemStack[5],
                new ItemStack(Material.COBBLESTONE, 1),
                1000L,
                VANILLA_IDENTITY);

        assertEquals(320L, plan.getInserted());
        assertEquals(680L, plan.getRemaining());
        assertEquals(1000L, plan.getInserted() + plan.getRemaining());
    }

    @Test
    public void fullInventoryLeavesTheWholeStackOnTheGround() {
        ItemStack[] inventory = new ItemStack[36];
        for (int slot = 0; slot < inventory.length; slot++) {
            inventory[slot] = new ItemStack(Material.DIRT, 64);
        }

        InventoryTransferPlan plan = InventoryTransferPlan.create(
                inventory,
                new ItemStack(Material.STONE, 1),
                64L,
                VANILLA_IDENTITY);

        assertEquals(0L, plan.getInserted());
        assertEquals(64L, plan.getRemaining());
    }

    private static long count(ItemStack[] contents, Material material) {
        long total = 0L;
        for (ItemStack item : contents) {
            if (item != null && item.getType() == material) {
                total += item.getAmount();
            }
        }
        return total;
    }
}
