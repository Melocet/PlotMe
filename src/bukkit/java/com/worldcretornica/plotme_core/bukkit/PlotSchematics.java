package com.worldcretornica.plotme_core.bukkit;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.entity.BaseEntity;
import com.sk89q.worldedit.entity.Entity;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.extent.clipboard.BlockArrayClipboard;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.BuiltInClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardWriter;
import com.sk89q.worldedit.function.operation.ForwardExtentCopy;
import com.sk89q.worldedit.function.operation.Operations;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.world.biome.BiomeType;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import com.worldcretornica.plotme_core.ClearReason;
import com.worldcretornica.plotme_core.Plot;
import com.worldcretornica.plotme_core.PlotMeCoreManager;
import com.worldcretornica.plotme_core.PlotMe_Core;
import com.worldcretornica.plotme_core.api.ICommandSender;
import com.worldcretornica.plotme_core.api.IPlotMe_GeneratorManager;
import com.worldcretornica.plotme_core.api.Vector;
import com.worldcretornica.plotme_core.bukkit.api.BukkitWorld;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.World;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * /plotme schematic: a plot's build saved to a .schem file and loaded back into a plot.
 *
 * <p>Export saves only the part of the plot that differs from a fresh plot (the build, its
 * basement, anything above the floor), with the plot's corner at floor height as the origin, so a
 * load puts it back exactly the same way on any plot. Files go to
 * {@code plugins/PlotMe/schematics/<owner uuid>/}; staff can drop ready-made ones into
 * {@code schematics/shared/}, which load centred on the plot, standing on the floor.
 *
 * <p>Import clears the plot through the normal (time-sliced) clear first, then pastes through an
 * extent that drops every block, biome and entity outside the plot, so nothing ever spills onto
 * the road or a neighbour. Files are read and written off the main thread.
 *
 * <p>Only touched when WorldEdit is enabled (see {@link #available()}).
 */
public final class PlotSchematics {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,32}");
    private static final String EXT = ".schem";
    public static final String SHARED_PREFIX = "shared/";

    private PlotSchematics() {
    }

    public static boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("WorldEdit");
    }

    public static boolean validName(String name) {
        return name != null && NAME.matcher(name).matches();
    }

    private static File root() {
        return new File(PlotMe_CorePlugin.getInstance().getDataFolder(), "schematics");
    }

    public static File folder(UUID owner) {
        return new File(root(), owner.toString());
    }

    public static File sharedFolder() {
        return new File(root(), "shared");
    }

    /** The file for a name: the owner's own, or a staff-provided one as {@code shared/<name>}. */
    public static File file(UUID owner, String name) {
        if (name.toLowerCase(Locale.ROOT).startsWith(SHARED_PREFIX)) {
            return new File(sharedFolder(), name.substring(SHARED_PREFIX.length()) + EXT);
        }
        return new File(folder(owner), name + EXT);
    }

    public static List<String> list(File dir) {
        List<String> out = new ArrayList<>();
        File[] files = dir.listFiles((d, n) -> n.endsWith(EXT));
        if (files != null) {
            for (File f : files) {
                out.add(f.getName().substring(0, f.getName().length() - EXT.length()));
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private static World bukkitWorld(Plot plot) {
        return ((BukkitWorld) plot.getWorld()).getWorld();
    }

    private static void sync(Runnable r) {
        Bukkit.getScheduler().runTask(PlotMe_CorePlugin.getInstance(), r);
    }

    private static void async(Runnable r) {
        Bukkit.getScheduler().runTaskAsynchronously(PlotMe_CorePlugin.getInstance(), r);
    }

    /**
     * Lowest and highest y that differ from a fresh plot, or null when nothing is built.
     * Reads chunk snapshots; empty sections above the floor are skipped whole.
     */
    private static int[] buildRange(Plot plot) {
        World w = bukkitWorld(plot);
        IPlotMe_GeneratorManager gen = PlotMeCoreManager.getInstance().getGenManager(plot.getWorld());
        Vector bottom = plot.getPlotBottomLoc();
        Vector top = plot.getPlotTopLoc();
        int floorY = gen.getGroundHeight();
        Material fill = gen.getFillBlockData().getMaterial();
        Material floor = gen.getFloorBlockData().getMaterial();
        int minY = w.getMinHeight();
        int maxY = w.getMaxHeight();
        int minSection = minY >> 4;
        int low = Integer.MAX_VALUE;
        int high = Integer.MIN_VALUE;
        for (int cx = bottom.getBlockX() >> 4; cx <= top.getBlockX() >> 4; cx++) {
            for (int cz = bottom.getBlockZ() >> 4; cz <= top.getBlockZ() >> 4; cz++) {
                ChunkSnapshot s = w.getChunkAt(cx, cz).getChunkSnapshot(false, false, false);
                int x0 = Math.max(bottom.getBlockX(), cx << 4);
                int x1 = Math.min(top.getBlockX(), (cx << 4) + 15);
                int z0 = Math.max(bottom.getBlockZ(), cz << 4);
                int z1 = Math.min(top.getBlockZ(), (cz << 4) + 15);
                for (int y = minY + 1; y < maxY; y++) {
                    if (y > floorY && s.isSectionEmpty((y >> 4) - minSection)) {
                        y = (((y >> 4) + 1) << 4) - 1; // jump to the top of this empty section
                        continue;
                    }
                    boolean differs = false;
                    for (int x = x0; x <= x1 && !differs; x++) {
                        for (int z = z0; z <= z1; z++) {
                            Material m = s.getBlockType(x & 15, y, z & 15);
                            boolean fresh = y < floorY ? m == fill : y == floorY ? m == floor : m.isAir();
                            if (!fresh) {
                                differs = true;
                                break;
                            }
                        }
                    }
                    if (differs) {
                        low = Math.min(low, y);
                        high = Math.max(high, y);
                    }
                }
            }
        }
        return low == Integer.MAX_VALUE ? null : new int[]{low, high};
    }

    /** Saves the plot's build as {@code name}. {@code reply} gets the outcome on the main thread. */
    public static void export(PlotMe_Core api, Plot plot, UUID owner, String name, Consumer<String> reply) {
        int[] range = buildRange(plot);
        if (range == null) {
            reply.accept(api.C("SchemEmpty"));
            return;
        }
        World w = bukkitWorld(plot);
        com.sk89q.worldedit.world.World ww = BukkitAdapter.adapt(w);
        Vector bottom = plot.getPlotBottomLoc();
        Vector top = plot.getPlotTopLoc();
        int floorY = PlotMeCoreManager.getInstance().getGenManager(plot.getWorld()).getGroundHeight();
        CuboidRegion region = new CuboidRegion(ww,
                BlockVector3.at(bottom.getBlockX(), range[0], bottom.getBlockZ()),
                BlockVector3.at(top.getBlockX(), range[1], top.getBlockZ()));
        BlockArrayClipboard clipboard = new BlockArrayClipboard(region);
        clipboard.setOrigin(BlockVector3.at(bottom.getBlockX(), floorY, bottom.getBlockZ()));
        try {
            ForwardExtentCopy copy = new ForwardExtentCopy(ww, region, clipboard, region.getMinimumPoint());
            copy.setCopyingEntities(true);
            copy.setCopyingBiomes(false);
            Operations.complete(copy);
        } catch (WorldEditException e) {
            reply.accept(api.C("SchemFailed", e.getMessage()));
            return;
        }
        File dir = folder(owner);
        File target = new File(dir, name + EXT);
        int height = range[1] - range[0] + 1;
        async(() -> {
            String result;
            try {
                Files.createDirectories(dir.toPath());
                File tmp = new File(dir, name + EXT + ".tmp");
                try (OutputStream out = new FileOutputStream(tmp);
                     ClipboardWriter writer = BuiltInClipboardFormat.SPONGE_V3_SCHEMATIC.getWriter(out)) {
                    writer.write(clipboard);
                }
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
                result = api.C("SchemSaved", name, height);
            } catch (IOException | RuntimeException e) {
                result = api.C("SchemFailed", String.valueOf(e.getMessage()));
            }
            String message = result;
            sync(() -> reply.accept(message));
        });
    }

    /**
     * Clears the plot and loads {@code file} into it. {@code exact}: a PlotMe export, placed the way
     * it was saved; otherwise centred on the plot, standing on the floor. {@code stillValid} is asked
     * again right before the paste (the owner may have changed meanwhile).
     */
    public static void load(PlotMe_Core api, Plot plot, File file, String label, boolean exact, ICommandSender sender,
                            java.util.function.BooleanSupplier stillValid, long maxBytes, Consumer<String> reply) {
        if (file.length() > maxBytes) {
            reply.accept(api.C("SchemTooBig"));
            return;
        }
        async(() -> {
            Clipboard read;
            String error = null;
            try {
                ClipboardFormat format = ClipboardFormats.findByFile(file);
                if (format == null) {
                    throw new IOException("unknown schematic format");
                }
                try (InputStream in = new FileInputStream(file); ClipboardReader reader = format.getReader(in)) {
                    read = reader.read();
                }
            } catch (IOException | RuntimeException e) {
                read = null;
                error = String.valueOf(e.getMessage());
            }
            Clipboard clipboard = read;
            String failure = error;
            sync(() -> {
                if (clipboard == null) {
                    reply.accept(api.C("SchemFailed", failure));
                    return;
                }
                place(api, plot, clipboard, label, exact, sender, stillValid, reply);
            });
        });
    }

    private static void place(PlotMe_Core api, Plot plot, Clipboard clipboard, String label, boolean exact,
                              ICommandSender sender, java.util.function.BooleanSupplier stillValid, Consumer<String> reply) {
        IPlotMe_GeneratorManager gen = PlotMeCoreManager.getInstance().getGenManager(plot.getWorld());
        int size = gen.getPlotSize();
        int floorY = gen.getGroundHeight();
        BlockVector3 dims = clipboard.getRegion().getMaximumPoint()
                .subtract(clipboard.getRegion().getMinimumPoint()).add(1, 1, 1);
        // A plot is at most size x 256 x size; twice that sideways is still trimmed sensibly,
        // anything bigger is someone else's map.
        if (dims.x() > size * 2 || dims.z() > size * 2 || (long) dims.x() * dims.y() * dims.z() > 4_000_000L) {
            reply.accept(api.C("SchemTooBig"));
            return;
        }
        if (!stillValid.getAsBoolean()) {
            reply.accept(api.C("SchemPlotChanged"));
            return;
        }
        Vector bottom = plot.getPlotBottomLoc();
        Vector top = plot.getPlotTopLoc();
        BlockVector3 min = clipboard.getRegion().getMinimumPoint();
        BlockVector3 origin = clipboard.getOrigin();
        BlockVector3 to;
        if (exact) {
            to = BlockVector3.at(bottom.getBlockX(), floorY, bottom.getBlockZ());
        } else {
            BlockVector3 wantMin = BlockVector3.at(
                    bottom.getBlockX() + Math.max(0, (size - dims.x()) / 2),
                    floorY + 1,
                    bottom.getBlockZ() + Math.max(0, (size - dims.z()) / 2));
            to = wantMin.add(origin.subtract(min));
        }
        boolean clipped = dims.x() > size || dims.z() > size;
        reply.accept(api.C("SchemLoading", label));
        PlotMeCoreManager.getInstance().clear(plot, sender, ClearReason.Clear, () -> {
            if (!stillValid.getAsBoolean()) {
                reply.accept(api.C("SchemPlotChanged"));
                return;
            }
            World w = bukkitWorld(plot);
            com.sk89q.worldedit.world.World ww = BukkitAdapter.adapt(w);
            try (EditSession session = WorldEdit.getInstance().newEditSessionBuilder().world(ww).maxBlocks(-1).build()) {
                Extent inside = new PlotOnly(session, bottom.getBlockX(), bottom.getBlockZ(), top.getBlockX(), top.getBlockZ(),
                        w.getMinHeight() + 1, w.getMaxHeight() - 1);
                Operations.complete(new ClipboardHolder(clipboard).createPaste(inside)
                        .to(to).ignoreAirBlocks(false).copyEntities(true).copyBiomes(false).build());
            } catch (WorldEditException | RuntimeException e) {
                reply.accept(api.C("SchemFailed", String.valueOf(e.getMessage())));
                return;
            }
            if (clipped) {
                reply.accept(api.C("SchemClipped"));
            }
            reply.accept(api.C("SchemPasted", label, plot.getId().getID()));
        });
    }

    /** Passes on only what lands inside the plot (x/z inclusive, y within the world). */
    private static final class PlotOnly extends AbstractDelegateExtent {
        private final int minX;
        private final int minZ;
        private final int maxX;
        private final int maxZ;
        private final int minY;
        private final int maxY;

        PlotOnly(Extent extent, int minX, int minZ, int maxX, int maxZ, int minY, int maxY) {
            super(extent);
            this.minX = minX;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxZ = maxZ;
            this.minY = minY;
            this.maxY = maxY;
        }

        private boolean inside(int x, int y, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ && y >= minY && y <= maxY;
        }

        @Override
        public <B extends BlockStateHolder<B>> boolean setBlock(BlockVector3 p, B block) throws WorldEditException {
            return inside(p.x(), p.y(), p.z()) && super.setBlock(p, block);
        }

        @Override
        public boolean setBiome(BlockVector3 p, BiomeType biome) {
            return inside(p.x(), p.y(), p.z()) && super.setBiome(p, biome);
        }

        @Override
        public Entity createEntity(com.sk89q.worldedit.util.Location location, BaseEntity entity) {
            if (!inside(location.getBlockX(), location.getBlockY(), location.getBlockZ())) {
                return null;
            }
            return super.createEntity(location, entity);
        }
    }
}
