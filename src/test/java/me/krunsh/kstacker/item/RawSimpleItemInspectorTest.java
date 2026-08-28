package me.krunsh.kstacker.item;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import org.junit.Test;

public class RawSimpleItemInspectorTest {

    @Test
    public void emptyTagIsSimple() {
        assertTrue(RawSimpleItemInspector.hasOnlyInternalKeys(
                Collections.emptySet()));
    }

    @Test
    public void internalTagsAreSimple() {
        assertTrue(RawSimpleItemInspector.hasOnlyInternalKeys(
                Collections.<String>singleton("kstacker-amount")));
        assertTrue(RawSimpleItemInspector.hasOnlyInternalKeys(
                Collections.<String>singleton("Slot")));
        assertTrue(RawSimpleItemInspector.hasOnlyInternalKeys(
                new HashSet<String>(Arrays.asList("kstacker-amount", "Slot"))));
    }

    @Test
    public void customAndCitTagsAreRejected() {
        assertFalse(RawSimpleItemInspector.hasOnlyInternalKeys(
                Collections.<String>singleton("sparrowmc-item")));
        assertFalse(RawSimpleItemInspector.hasOnlyInternalKeys(
                Collections.<String>singleton("display")));
        assertFalse(RawSimpleItemInspector.hasOnlyInternalKeys(
                new HashSet<String>(Arrays.asList("kstacker-amount", "ench"))));
        assertFalse(RawSimpleItemInspector.hasOnlyInternalKeys(null));
    }
}
