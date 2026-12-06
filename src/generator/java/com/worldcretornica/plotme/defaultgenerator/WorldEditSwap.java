package com.worldcretornica.plotme.defaultgenerator;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.worldcretornica.plotme_core.api.Vector;
import org.bukkit.World;

import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Swaps the contents of two equally sized plots through WorldEdit (blocks, block entities and
 * biomes; entities stay put). Only loaded when WorldEdit is enabled, so the rest of the generator
 * never needs it on the classpath.
 */
final class WorldEditSwap {

    private WorldEditSwap() {}

    static boolean swap(World world, Vector aBottom, Vector aTop, Vector bBottom, Vector bTop) {
        com.sk89q.worldedit.world.World w = BukkitAdapter.adapt(world);
        int minY = world.getMinHeight() + 1; // the bedrock floor stays
        int maxY = world.getMaxHeight() - 1;
        CuboidRegion a = new CuboidRegion(w, BlockVector3.at(aBottom.getBlockX(), minY, aBottom.getBlockZ()),
                BlockVector3.at(aTop.getBlockX(), maxY, aTop.getBlockZ()));
        CuboidRegion b = new CuboidRegion(w, BlockVector3.at(bBottom.getBlockX(), minY, bBottom.getBlockZ()),
                BlockVector3.at(bTop.getBlockX(), maxY, bTop.getBlockZ()));
        try (EditSession session = WorldEdit.getInstance().newEditSessionBuilder().world(w).maxBlocks(-1).build()) {
            BlockArrayClipboard copyA = copy(session, a);
            BlockArrayClipboard copyB = copy(session, b);
            paste(session, copyA, b.getMinimumPoint());
            paste(session, copyB, a.getMinimumPoint());
            return true;
        } catch (WorldEditException e) {
            Logger.getLogger("PlotMe").log(Level.WARNING, "Could not move the plot", e);
            return false;
        }
    }

    private static BlockArrayClipboard copy(EditSession session, CuboidRegion region) throws WorldEditException {
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(region.getMinimumPoint());
        ForwardExtentCopy copy = new ForwardExtentCopy(session, region, clipboard, region.getMinimumPoint());
        copy.setCopyingEntities(false);
        copy.setCopyingBiomes(true);
        Operations.complete(copy);
        return clipboard;
    }

    private static void paste(EditSession session, BlockArrayClipboard clipboard, BlockVector3 to) throws WorldEditException {
        Operations.complete(new ClipboardHolder(clipboard).createPaste(session)
                .to(to).ignoreAirBlocks(false).copyBiomes(true).copyEntities(false).build());
    }
}
