package com.worldcretornica.plotme_core.bukkit;

import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.entity.Entity;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.worldcretornica.plotme_core.Plot;
import com.worldcretornica.plotme_core.PlotMeCoreManager;
import com.worldcretornica.plotme_core.PlotMe_Core;
import com.worldcretornica.plotme_core.api.IPlayer;
import com.worldcretornica.plotme_core.api.IWorld;
import com.worldcretornica.plotme_core.api.Location;

import java.util.Optional;
import java.util.UUID;

/**
 * Masks a WorldEdit edit to the plots the player may build on: their own, plots they are a
 * member of (TRUSTED only while the owner is online), and merged road strips of those. Blocks,
 * biomes and new entities (//paste -e) outside are dropped. The world is the edit session's,
 * not the one the player stands in.
 */
class PlotMeWorldEdit extends AbstractDelegateExtent {

    private final PlotMe_Core api;
    private final PlotMeCoreManager manager = PlotMeCoreManager.getInstance();
    private final IPlayer player;
    private final UUID actorId;
    private final IWorld world;

    public PlotMeWorldEdit(PlotMe_Core api, Extent extent, Actor actor, IWorld world) {
        super(extent);
        this.api = api;
        this.actorId = actor.getUniqueId();
        this.player = api.getServerBridge().getPlayer(actorId);
        this.world = world;
        this.everywhere = player != null && manager.isPlayerIgnoringWELimit(player);
    }

    /** Worked out once per edit: the answer can't change while one edit runs. */
    private final boolean everywhere;
    /**
     * Decisions per block column (x, z): plot lookups, membership and the owner-online check run
     * once per column instead of once per block, which matters for a big //set.
     */
    private final java.util.HashMap<Long, Boolean> columns = new java.util.HashMap<>();
    private long lastColumn = Long.MIN_VALUE;
    private boolean lastAnswer;

    private boolean mayEdit(int x, int y, int z) {
        if (player == null) {
            return false;
        }
        if (everywhere) {
            return true;
        }
        long key = ((long) x << 32) | (z & 0xFFFFFFFFL);
        if (key == lastColumn) {
            return lastAnswer;
        }
        Boolean known = columns.get(key);
        if (known == null) {
            if (columns.size() >= 65_536) {
                columns.clear(); // huge selections: keep memory bounded, the plot lookups stay cheap enough
            }
            known = decide(x, y, z);
            columns.put(key, known);
        }
        lastColumn = key;
        lastAnswer = known;
        return known;
    }

    private boolean decide(int x, int y, int z) {
        Plot plot = manager.getPlotOrMergedRoad(new Location(world, x, y, z));
        if (plot == null) {
            return false;
        }
        if (plot.getOwnerId().equals(actorId)) {
            return true;
        }
        Optional<Plot.AccessLevel> member = plot.isMember(actorId);
        return member.isPresent()
                && !(member.get() == Plot.AccessLevel.TRUSTED
                        && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline());
    }

    @Override
    public <B extends BlockStateHolder<B>> boolean setBlock(BlockVector3 location, B block) throws WorldEditException {
        return mayEdit(location.x(), location.y(), location.z()) && super.setBlock(location, block);
    }

    @Override
    public boolean setBiome(BlockVector3 position, BiomeType biome) {
        return mayEdit(position.x(), position.y(), position.z()) && super.setBiome(position, biome);
    }

    @Override
    public Entity createEntity(com.sk89q.worldedit.util.Location location, BaseEntity entity) {
        if (!mayEdit(location.getBlockX(), location.getBlockY(), location.getBlockZ())) {
            return null;
        }
        return super.createEntity(location, entity);
    }
}
