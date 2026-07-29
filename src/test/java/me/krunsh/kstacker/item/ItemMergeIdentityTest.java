package me.krunsh.kstacker.item;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.Test;

public class ItemMergeIdentityTest {

    @Test
    public void differentCitOrCustomNbtNeverMerge() {
        Map<String, String> azurite = tags("sparrowmc-item", "azurite");
        Map<String, String> saphir = tags("sparrowmc-item", "saphir");
        assertFalse(ItemMergeIdentity.compatible("DIAMOND", (short) 0, azurite,
                "DIAMOND", (short) 0, saphir));

        Map<String, String> customA = tags("custom-owner", "alice");
        Map<String, String> customB = tags("custom-owner", "bob");
        assertFalse(ItemMergeIdentity.compatible("STONE", (short) 0, customA,
                "STONE", (short) 0, customB));
    }

    @Test
    public void internalLogicalAmountDoesNotChangeIdentity() {
        Map<String, String> first = tags("sparrowmc-item", "azurite");
        Map<String, String> second = tags("sparrowmc-item", "azurite");
        // kstacker-amount est retire avant la construction de ces identites.
        assertTrue(ItemMergeIdentity.compatible("DIAMOND", (short) 0, first,
                "DIAMOND", (short) 0, second));
    }

    private static Map<String, String> tags(String key, String value) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put(key, value);
        return result;
    }
}
