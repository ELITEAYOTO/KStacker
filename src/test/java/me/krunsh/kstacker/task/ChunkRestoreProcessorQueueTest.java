package me.krunsh.kstacker.task;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.util.UUID;

import org.bukkit.Chunk;
import org.bukkit.World;
import org.junit.Test;

public class ChunkRestoreProcessorQueueTest {

    @Test
    public void duplicateLoadIsCollapsedAndUnloadCancelsInConstantState() {
        UUID worldId = UUID.randomUUID();
        Chunk chunk = chunk(worldId, 12, -4);
        Chunk sameCoordinates = chunk(worldId, 12, -4);
        ChunkRestoreProcessor processor = new ChunkRestoreProcessor(null);

        assertTrue(processor.queueChunk(chunk));
        assertFalse(processor.queueChunk(sameCoordinates));
        assertEquals(1, processor.getPendingChunkCount());

        processor.cancelChunk(sameCoordinates);
        assertEquals(0, processor.getPendingChunkCount());
        assertEquals(1L, processor.getChunksDiscarded());
    }

    private static Chunk chunk(UUID worldId, int x, int z) {
        World world = (World) Proxy.newProxyInstance(
                World.class.getClassLoader(),
                new Class<?>[] { World.class },
                (proxy, method, args) -> {
                    if ("getUID".equals(method.getName())) return worldId;
                    return primitiveDefault(method.getReturnType());
                });

        return (Chunk) Proxy.newProxyInstance(
                Chunk.class.getClassLoader(),
                new Class<?>[] { Chunk.class },
                (proxy, method, args) -> {
                    if ("getWorld".equals(method.getName())) return world;
                    if ("getX".equals(method.getName())) return x;
                    if ("getZ".equals(method.getName())) return z;
                    return primitiveDefault(method.getReturnType());
                });
    }

    private static Object primitiveDefault(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == byte.class) return (byte) 0;
        if (type == short.class) return (short) 0;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0F;
        if (type == double.class) return 0D;
        if (type == char.class) return '\0';
        return null;
    }
}
