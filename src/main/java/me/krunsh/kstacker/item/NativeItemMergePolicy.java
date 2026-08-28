package me.krunsh.kstacker.item;

/**
 * Decides who owns a native Minecraft item merge.
 *
 * When KStacker can manage both entities, the vanilla merge must be cancelled:
 * only the KStacker transaction is then allowed to change their quantities.
 */
public final class NativeItemMergePolicy {

    private NativeItemMergePolicy() {}

    public static boolean shouldCancel(boolean itemStackingEnabled,
                                       boolean sourceAllowed,
                                       boolean targetAllowed,
                                       boolean sourceStackable,
                                       boolean targetStackable) {
        return itemStackingEnabled
                && sourceAllowed
                && targetAllowed
                && sourceStackable
                && targetStackable;
    }
}
