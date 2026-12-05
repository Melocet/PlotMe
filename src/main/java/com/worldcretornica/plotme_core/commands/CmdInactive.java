package com.worldcretornica.plotme_core.commands;

import com.worldcretornica.plotme_core.ClearReason;
import com.worldcretornica.plotme_core.OwnerActivity;
import com.worldcretornica.plotme_core.PermissionNames;
import com.worldcretornica.plotme_core.Plot;
import com.worldcretornica.plotme_core.PlotMe_Core;
import com.worldcretornica.plotme_core.api.ICommandSender;
import com.worldcretornica.plotme_core.api.IPlayer;
import com.worldcretornica.plotme_core.api.IWorld;
import com.worldcretornica.plotme_core.api.Location;
import com.worldcretornica.plotme_core.api.Vector;
import com.worldcretornica.plotme_core.api.event.PlotResetEvent;
import com.worldcretornica.plotme_core.utils.ListPartition;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Finds plots whose owner hasn't been on for a while, nearest to where you stand first, so
 * staff can free up the good spots near spawn.
 *
 * <pre>
 * /plotme inactive [days] [radius] [page]          list (default 30 days, any distance)
 * /plotme inactive reset &lt;days&gt; &lt;radius&gt;          how many would be reset
 * /plotme inactive reset &lt;days&gt; &lt;radius&gt; confirm  reset them
 * </pre>
 * Radius is in blocks from you (0 = no limit). Protected plots are never listed or reset.
 */
public class CmdInactive extends PlotCommand {

    private static final int DEFAULT_DAYS = 30;

    public CmdInactive(PlotMe_Core instance) {
        super(instance);
    }

    @Override
    public String getName() {
        return "inactive";
    }

    @Override
    public boolean execute(ICommandSender sender, String[] args) {
        IPlayer player = (IPlayer) sender;
        if (!player.hasPermission(PermissionNames.ADMIN_INACTIVE)) {
            return false;
        }
        IWorld world = player.getWorld();
        if (!manager.isPlotWorld(world)) {
            player.sendMessage(C("NotPlotWorld"));
            return true;
        }
        boolean reset = args.length > 1 && args[1].equalsIgnoreCase("reset");
        int at = reset ? 2 : 1;
        Integer days = args.length > at ? number(args[at]) : Integer.valueOf(DEFAULT_DAYS);
        Integer radius = args.length > at + 1 ? number(args[at + 1]) : Integer.valueOf(0);
        if (days == null || radius == null || days < 1) {
            player.sendMessage(getUsage());
            return true;
        }
        List<Found> found = find(world, player.getLocation(), days, radius);

        if (!reset) {
            int page = args.length > at + 2 ? page(args[at + 2]) : 1;
            list(player, found, days, radius, page);
            return true;
        }
        if (args.length <= at + 2 || !args[at + 2].equalsIgnoreCase("confirm")) {
            player.sendMessage("§e" + found.size() + " §7plots (" + groups(found) + " owners) inactive for §e" + days
                    + "+ days§7" + where(radius) + " would be reset. Their builds are deleted.");
            player.sendMessage("§7To do it: §b/plotme inactive reset " + days + " " + radius + " confirm");
            return true;
        }
        int done = 0;
        for (Found f : found) {
            Plot plot = f.plot();
            if (manager.getPlotById(plot.getId(), world) != plot) {
                continue; // reset already, e.g. as part of a merged group
            }
            PlotResetEvent event = new PlotResetEvent(plot, player);
            plugin.getEventBus().post(event);
            if (event.isCancelled()) {
                continue;
            }
            manager.clear(plot, player, ClearReason.Reset);
            manager.deletePlot(plot);
            done++;
        }
        player.sendMessage("§aResetting §e" + done + " §ainactive plots. Each one says so in chat when it is cleared.");
        plugin.getLogger().info(player.getName() + " reset " + done + " plots inactive for " + days + "+ days" + where(radius));
        return true;
    }

    /** A plot, its owner's days away and its distance to the sender. */
    private record Found(Plot plot, long days, int distance) {
    }

    private List<Found> find(IWorld world, Location from, int days, int radius) {
        List<Found> out = new ArrayList<>();
        Map<UUID, Long> away = new HashMap<>(); // one lookup per owner
        for (Plot plot : plugin.getSqlManager().getPlots()) {
            if (!world.equals(plot.getWorld()) || plot.isProtected()) {
                continue;
            }
            long d = away.computeIfAbsent(plot.getOwnerId(), id -> OwnerActivity.daysAway(plot));
            if (d < days) {
                continue;
            }
            Vector middle = plot.getMiddle();
            int distance = (int) Math.round(Math.hypot(middle.getX() - from.getX(), middle.getZ() - from.getZ()));
            if (radius > 0 && distance > radius) {
                continue;
            }
            out.add(new Found(plot, d, distance));
        }
        out.sort(Comparator.comparingInt(Found::distance));
        return out;
    }

    private void list(IPlayer player, List<Found> found, int days, int radius, int page) {
        if (found.isEmpty()) {
            player.sendMessage("§7No plots inactive for §e" + days + "+ days§7" + where(radius) + ".");
            return;
        }
        List<List<Found>> pages = ListPartition.partition(found, 10);
        page = clampPage(page, pages.size());
        player.sendMessage("§6Inactive " + days + "+ days" + where(radius) + " §7(" + found.size() + " plots, page "
                + page + "/" + pages.size() + ", nearest first)");
        for (Found f : pages.get(page - 1)) {
            player.sendMessage("§b" + f.plot().getId() + " §f" + f.plot().getOwner() + " §7last seen §e" + f.days()
                    + "d §7ago, §f" + f.distance() + "m §7away");
        }
        player.sendMessage("§7Visit: §b/plotme tp <id>§7, reset all listed: §b/plotme inactive reset " + days + " " + radius);
    }

    private static int groups(List<Found> found) {
        return (int) found.stream().map(f -> f.plot().getOwnerId()).distinct().count();
    }

    private static String where(int radius) {
        return radius > 0 ? " within " + radius + "m of you" : "";
    }

    private static Integer number(String raw) {
        try {
            int n = Integer.parseInt(raw.trim());
            return n < 0 ? null : n;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Override
    public String getUsage() {
        return "§eUsage: §b/plotme inactive [days] [radius] [page] §7or §b/plotme inactive reset <days> <radius> [confirm]";
    }
}
