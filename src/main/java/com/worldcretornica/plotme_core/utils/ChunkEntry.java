package com.worldcretornica.plotme_core.utils;

import com.worldcretornica.plotme_core.api.Vector;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * One chunk's share of a plot clear, driven by PlotMeSpool a few milliseconds per tick. Every
 * block inside the plot's interior is reset to the generator pattern: fill below the road, plot
 * floor at road height, air above. Walls and neighbouring plots are never touched.
 *
 * <p>Why it is fast:
 * <ul>
 *   <li>The chunk is loaded asynchronously ({@link #prepare}) and held by a plugin ticket, so a
 *       clear far from any player never stalls the main thread on disk I/O.</li>
 *   <li>Reads go through one {@link ChunkSnapshot} (plain palette lookups, no Block objects).
 *       A 16-high section that is all air and lies above the floor is skipped in one check, so
 *       the empty sky over a plot costs almost nothing.</li>
 *   <li>Only blocks that are actually wrong are written, with physics off. The server sends those
 *       changes to clients in its normal batched block-update packets, so no chunk resend.</li>
 * </ul>
 * Snapshot reads stay valid while the clear runs because the plot is locked: nobody but this
 * class changes blocks in its interior.
 */
public class ChunkEntry {

    private static final Plugin PLUGIN = JavaPlugin.getProvidingPlugin(ChunkEntry.class);

    private final World world;
    private final int cx;
    private final int cz;

    private final int minX;
    private final int maxX;
    private final int minZ;
    private final int maxZ;

    private final int minY;
    private final int maxY;
    private final int minSection;

    private final BlockData fill;
    private final BlockData floor;
    private final BlockData air = Material.AIR.createBlockData();
    private final boolean fillExact;
    private final boolean floorExact;
    private final int floorY;

    private boolean prepared;
    private Chunk chunk;
    private ChunkSnapshot snapshot;
    /** Bottom of the next section to clear; the chunk is done once it reaches maxY. */
    private int nextY;

    public ChunkEntry(World world, ChunkCoords coords, Vector plotBottom, Vector plotTop,
                      BlockData fill, BlockData floor, int floorY) {
        this.world = world;
        this.cx = coords.x();
        this.cz = coords.z();
        int chunkMinX = cx << 4;
        int chunkMinZ = cz << 4;
        this.minX = Math.max(plotBottom.getBlockX(), chunkMinX);
        this.maxX = Math.min(plotTop.getBlockX(), chunkMinX + 15);
        this.minZ = Math.max(plotBottom.getBlockZ(), chunkMinZ);
        this.maxZ = Math.min(plotTop.getBlockZ(), chunkMinZ + 15);
        this.minY = world.getMinHeight();
        this.maxY = world.getMaxHeight();
        this.minSection = minY >> 4;
        this.fill = fill;
        this.floor = floor;
        this.fillExact = hasState(fill);
        this.floorExact = hasState(floor);
        this.floorY = floorY;
        this.nextY = minY + 1; // the bedrock floor stays
    }

    /** True when the block has properties (slab half, log axis, snowy...) worth comparing. */
    private static boolean hasState(BlockData data) {
        return !data.getAsString().equals(data.getMaterial().getKey().toString());
    }

    private boolean empty() {
        return minX > maxX || minZ > maxZ;
    }

    /** Holds the chunk with a ticket and starts loading it off the main thread. Main thread only. */
    public void prepare() {
        if (prepared || empty()) {
            return;
        }
        prepared = true;
        world.addPluginChunkTicket(cx, cz, PLUGIN);
        world.getChunkAtAsync(cx, cz);
    }

    /** False while the chunk is still loading; the spool waits for the next tick then. */
    public boolean ready() {
        return empty() || world.isChunkLoaded(cx, cz);
    }

    /**
     * Clears sections until the chunk is done or {@code deadline} (System.nanoTime) has passed,
     * always at least one section. Call only when {@link #ready()}.
     *
     * @return true when the chunk is finished
     */
    public boolean step(long deadline) {
        if (empty()) {
            return true;
        }
        if (chunk == null) {
            prepare();
            chunk = world.getChunkAt(cx, cz);
            snapshot = chunk.getChunkSnapshot(false, false, false);
        }
        do {
            int top = Math.min(((nextY >> 4) + 1) << 4, maxY); // end of this section
            if (!(nextY > floorY && snapshot.isSectionEmpty((nextY >> 4) - minSection))) {
                clearSlice(nextY, top);
            }
            nextY = top;
        } while (nextY < maxY && System.nanoTime() < deadline);
        if (nextY >= maxY) {
            finish();
            return true;
        }
        return false;
    }

    private void clearSlice(int fromY, int toY) {
        for (int y = fromY; y < toY; ++y) {
            BlockData target;
            boolean exact;
            if (y < floorY) {
                target = fill;
                exact = fillExact;
            } else if (y == floorY) {
                target = floor;
                exact = floorExact;
            } else {
                target = air;
                exact = false;
            }
            Material want = target.getMaterial();
            for (int x = minX; x <= maxX; ++x) {
                int rx = x & 15;
                for (int z = minZ; z <= maxZ; ++z) {
                    int rz = z & 15;
                    Material have = snapshot.getBlockType(rx, y, rz);
                    boolean ok = exact
                            ? have == want && snapshot.getBlockData(rx, y, rz).equals(target)
                            : have == want || (want.isAir() && have.isAir()); // cave air is fine too
                    if (!ok) {
                        chunk.getBlock(rx, y, rz).setBlockData(target, false);
                    }
                }
            }
        }
    }

    /** Lets the chunk go again. Safe to call more than once. */
    public void finish() {
        if (prepared) {
            prepared = false;
            world.removePluginChunkTicket(cx, cz, PLUGIN);
        }
        snapshot = null;
        chunk = null;
    }
}
