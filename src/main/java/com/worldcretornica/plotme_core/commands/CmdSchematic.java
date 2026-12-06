package com.worldcretornica.plotme_core.commands;

import com.worldcretornica.plotme_core.PermissionNames;
import com.worldcretornica.plotme_core.Plot;
import com.worldcretornica.plotme_core.PlotMe_Core;
import com.worldcretornica.plotme_core.api.ICommandSender;
import com.worldcretornica.plotme_core.api.IPlayer;
import com.worldcretornica.plotme_core.bukkit.PlotSchematics;

import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /plotme schematic export|import|list|delete [name]: save the plot's build to a schematic and
 * load one back into a plot (cleared first, never spilling outside it). Needs WorldEdit.
 * Owners use their own plot; plotme.admin.schematic works on any plot and skips the limits.
 */
public class CmdSchematic extends PlotCommand {

    /** Last load per player, for the cooldown. */
    private static final Map<UUID, Long> LAST_LOAD = new ConcurrentHashMap<>();

    public CmdSchematic(PlotMe_Core instance) {
        super(instance);
    }

    @Override
    public String getName() {
        return "schematic";
    }

    @Override
    public List<String> getAliases() {
        return Collections.singletonList("schem");
    }

    @Override
    public boolean execute(ICommandSender sender, String[] args) {
        if (!(sender instanceof IPlayer player)) {
            sender.sendMessage("§cOnly players can use schematics.");
            return true;
        }
        boolean admin = player.hasPermission(PermissionNames.ADMIN_SCHEMATIC);
        if (!admin && !player.hasPermission(PermissionNames.USER_SCHEMATIC)) {
            return false;
        }
        if (!PlotSchematics.available()) {
            player.sendMessage(C("SchemNoWorldEdit"));
            return true;
        }
        String action = args.length > 1 ? args[1].toLowerCase(Locale.ROOT) : "";
        UUID me = player.getUniqueId();
        int limit = plugin.getConfig().getInt("schematic-limit", 10);

        if ("list".equals(action)) {
            List<String> mine = PlotSchematics.list(PlotSchematics.folder(me));
            if (mine.isEmpty()) {
                player.sendMessage(C("SchemNone"));
            } else {
                player.sendMessage(C("SchemList", mine.size(), limit, String.join(", ", mine)));
            }
            List<String> shared = PlotSchematics.list(PlotSchematics.sharedFolder());
            if (!shared.isEmpty()) {
                player.sendMessage(C("SchemListShared", String.join(", ", shared)));
            }
            return true;
        }
        if (args.length < 3 || !("export".equals(action) || "import".equals(action) || "delete".equals(action))) {
            player.sendMessage(getUsage());
            return true;
        }
        String name = args[2];
        boolean shared = name.toLowerCase(Locale.ROOT).startsWith(PlotSchematics.SHARED_PREFIX);
        String bare = shared ? name.substring(PlotSchematics.SHARED_PREFIX.length()) : name;
        if (!PlotSchematics.validName(bare) || (shared && !"import".equals(action))) {
            player.sendMessage(C("SchemBadName"));
            return true;
        }

        if ("delete".equals(action)) {
            File f = PlotSchematics.file(me, bare);
            if (!f.isFile()) {
                player.sendMessage(C("SchemNotFound", bare));
            } else if (f.delete()) {
                player.sendMessage(C("SchemDeleted", bare));
            } else {
                player.sendMessage(C("SchemFailed", "could not delete the file"));
            }
            return true;
        }

        if (!manager.isPlotWorld(player.getWorld())) {
            player.sendMessage(C("NotPlotWorld"));
            return true;
        }
        Plot plot = manager.getPlot(player);
        if (plot == null) {
            player.sendMessage(C("NoPlotFound"));
            return true;
        }
        if (!admin && !me.equals(plot.getOwnerId())) {
            player.sendMessage(C("MsgDoNotOwnPlot"));
            return true;
        }
        if (!plot.getMergedWith().isEmpty()) {
            player.sendMessage(C("SchemMerged"));
            return true;
        }
        if (plugin.isPlotLocked(plot.getWorld(), plot.getId())) {
            player.sendMessage(C("PlotLocked"));
            return true;
        }

        if ("export".equals(action)) {
            File target = PlotSchematics.file(me, bare);
            if (!admin && !target.isFile() && PlotSchematics.list(PlotSchematics.folder(me)).size() >= limit) {
                player.sendMessage(C("SchemLimit", limit));
                return true;
            }
            player.sendMessage(C("SchemSaving", bare));
            PlotSchematics.export(plugin, plot, me, bare, player::sendMessage);
            return true;
        }

        // import
        if (plot.isProtected()) {
            player.sendMessage(C("SchemProtected"));
            return true;
        }
        File file = PlotSchematics.file(me, name);
        if (!file.isFile()) {
            player.sendMessage(C("SchemNotFound", name));
            return true;
        }
        if (!admin) {
            long cooldown = 1000L * plugin.getConfig().getInt("schematic-cooldown-seconds", 60);
            long since = System.currentTimeMillis() - LAST_LOAD.getOrDefault(me, 0L);
            if (since < cooldown) {
                player.sendMessage(C("SchemWait", (cooldown - since + 999) / 1000));
                return true;
            }
            LAST_LOAD.put(me, System.currentTimeMillis());
        }
        UUID owner = plot.getOwnerId();
        long maxBytes = 1024L * plugin.getConfig().getInt("schematic-max-file-kb", 2048);
        PlotSchematics.load(plugin, plot, file, name, !shared, player,
                () -> owner.equals(plot.getOwnerId()) && manager.getPlotById(plot.getId(), plot.getWorld()) == plot,
                maxBytes, player::sendMessage);
        return true;
    }

    @Override
    public String getUsage() {
        return C("CmdSchematicUsage");
    }
}
