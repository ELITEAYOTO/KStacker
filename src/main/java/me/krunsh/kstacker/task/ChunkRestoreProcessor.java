package me.krunsh.kstacker.task;

import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import me.krunsh.kstacker.KStacker;

/**
 * Restores KStacker entities from loaded chunks in bounded slices.
 *
 * A chunk entity snapshot is obtained only once. NBT restoration then advances
 * over several ticks and restored entities reuse the normal item/mob queues.
 */
public final class ChunkRestoreProcessor implements Runnable {

    private static final class ChunkKey {
        final UUID worldId;
        final int x;
        final int z;

        ChunkKey(Chunk chunk) {
            World world = chunk.getWorld();
            this.worldId = world == null ? null : world.getUID();
            this.x = chunk.getX();
            this.z = chunk.getZ();
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof ChunkKey)) return false;
            ChunkKey key = (ChunkKey) other;
            return x == key.x && z == key.z
                    && (worldId == key.worldId
                    || (worldId != null && worldId.equals(key.worldId)));
        }

        @Override
        public int hashCode() {
            int result = worldId == null ? 0 : worldId.hashCode();
            result = 31 * result + x;
            return 31 * result + z;
        }
    }

    private static final class RestoreJob {
        final RestoreRequest request;
        final Entity[] entities;
        int index;

        RestoreJob(RestoreRequest request, Entity[] entities) {
            this.request = request;
            this.entities = entities;
        }
    }

    private static final class RestoreRequest {
        final Chunk chunk;
        final ChunkKey key;

        RestoreRequest(Chunk chunk, ChunkKey key) {
            this.chunk = chunk;
            this.key = key;
        }
    }

    private final KStacker plugin;
    private final Queue<RestoreRequest> pendingChunks =
            new ConcurrentLinkedQueue<>();
    private final ConcurrentHashMap<ChunkKey, RestoreRequest> queuedRequests =
            new ConcurrentHashMap<>();

    private RestoreJob activeJob;

    private long chunksQueued;
    private long chunksCompleted;
    private long chunksDiscarded;
    private long entitiesInspected;
    private long itemsRestored;
    private long mobsRestored;
    private int maximumPending;

    public ChunkRestoreProcessor(KStacker plugin) {
        this.plugin = plugin;
    }

    public boolean queueChunk(Chunk chunk) {
        if (chunk == null) return false;
        ChunkKey key = new ChunkKey(chunk);
        RestoreRequest request = new RestoreRequest(chunk, key);
        if (queuedRequests.putIfAbsent(key, request) != null) return false;
        if (!pendingChunks.offer(request)) {
            queuedRequests.remove(key, request);
            return false;
        }

        chunksQueued++;
        maximumPending = Math.max(maximumPending, getPendingChunkCount());
        return true;
    }

    /** Also covers chunks that were already loaded before KStacker enabled. */
    public int queueAlreadyLoadedChunks() {
        int queued = 0;
        for (World world : plugin.getServer().getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                if (queueChunk(chunk)) queued++;
            }
        }
        return queued;
    }

    public void cancelChunk(Chunk chunk) {
        if (chunk == null) return;
        ChunkKey key = new ChunkKey(chunk);
        RestoreRequest cancelled = queuedRequests.remove(key);
        if (cancelled == null) return;

        if (activeJob != null && activeJob.request == cancelled) {
            activeJob = null;
        }
        // A queued-but-not-active request remains as a cheap tombstone in the
        // queue. The poll path skips it in O(1), avoiding an unload-time scan.
        chunksDiscarded++;
    }

    @Override
    public void run() {
        if (pendingChunks.isEmpty() && activeJob == null) return;

        long started = System.nanoTime();
        long maximumNanos = plugin.getConfigManager()
                .getChunkRestoreTimeBudgetNanos();
        int maximumEntities = plugin.getConfigManager()
                .getChunkRestoreMaxEntitiesPerTick();
        int maximumChunksStarted = plugin.getConfigManager()
                .getChunkRestoreMaxChunksStartedPerTick();

        int processed = 0;
        int chunksStarted = 0;

        while (ChunkRestoreWorkBudget.canProcess(
                processed,
                maximumEntities,
                System.nanoTime() - started,
                maximumNanos)) {
            if (activeJob == null) {
                if (chunksStarted >= maximumChunksStarted) break;
                RestoreRequest request = pendingChunks.poll();
                if (request == null) break;
                if (queuedRequests.get(request.key) != request) {
                    continue;
                }
                chunksStarted++;

                Chunk chunk = request.chunk;
                if (!chunk.isLoaded()) {
                    queuedRequests.remove(request.key, request);
                    chunksDiscarded++;
                    continue;
                }

                Entity[] entities = chunk.getEntities();
                activeJob = new RestoreJob(request, entities);

                if (entities.length == 0) {
                    completeActiveJob();
                    continue;
                }
            }

            if (!activeJob.request.chunk.isLoaded()) {
                discardActiveJob();
                continue;
            }

            if (activeJob.index >= activeJob.entities.length) {
                completeActiveJob();
                continue;
            }

            restoreEntity(activeJob.entities[activeJob.index++]);
            entitiesInspected++;
            processed++;

            if (activeJob.index >= activeJob.entities.length) {
                completeActiveJob();
            }
        }
    }

    private void restoreEntity(Entity entity) {
        if (entity == null || entity.isDead() || !entity.isValid()) return;

        if (entity instanceof Item
                && plugin.getConfigManager().isItemStackingEnabled()) {
            Item item = (Item) entity;
            if (plugin.getItemStackService().restoreFromChunk(item)) {
                itemsRestored++;
                plugin.getSpawnBatchProcessor().queueItem(item);
            }
            return;
        }

        if (entity instanceof LivingEntity
                && !(entity instanceof Player)
                && plugin.getConfigManager().isMobStackingEnabled()) {
            LivingEntity mob = (LivingEntity) entity;
            if (plugin.getMobStackService().restoreFromChunk(mob)) {
                mobsRestored++;
                plugin.getSpawnBatchProcessor().queueMob(mob);
            }
        }
    }

    private void completeActiveJob() {
        queuedRequests.remove(activeJob.request.key, activeJob.request);
        chunksCompleted++;
        activeJob = null;
    }

    private void discardActiveJob() {
        queuedRequests.remove(activeJob.request.key, activeJob.request);
        chunksDiscarded++;
        activeJob = null;
    }

    public int getPendingChunkCount() {
        return queuedRequests.size();
    }

    public long getChunksQueued() { return chunksQueued; }
    public long getChunksCompleted() { return chunksCompleted; }
    public long getChunksDiscarded() { return chunksDiscarded; }
    public long getEntitiesInspected() { return entitiesInspected; }
    public long getItemsRestored() { return itemsRestored; }
    public long getMobsRestored() { return mobsRestored; }
    public int getMaximumPending() { return maximumPending; }

    public void clear() {
        pendingChunks.clear();
        queuedRequests.clear();
        activeJob = null;
    }
}
