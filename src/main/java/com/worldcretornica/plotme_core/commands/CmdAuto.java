package com.worldcretornica.plotme_core.commands;

import com.worldcretornica.plotme_core.PermissionNames;
import com.worldcretornica.plotme_core.PlotId;
import com.worldcretornica.plotme_core.PlotMapInfo;
import com.worldcretornica.plotme_core.PlotMe_Core;
import com.worldcretornica.plotme_core.api.ICommandSender;
import com.worldcretornica.plotme_core.api.IPlayer;
import com.worldcretornica.plotme_core.api.IWorld;
import com.worldcretornica.plotme_core.api.event.PlotCreateEvent;
import net.milkbowl.vault.economy.EconomyResponse;

import java.util.UUID;

public class CmdAuto extends PlotCommand {

    public CmdAuto(PlotMe_Core instance) {
        super(instance);
    }

    public String getName() {
        return "auto";
    }

    public boolean execute(ICommandSender sender, String[] args) {
        final IPlayer player = (IPlayer) sender;
        if (player.hasPermission(PermissionNames.USER_AUTO)) {
            if (manager.isPlotWorld(player) || plugin.getConfig().getBoolean("allowWorldTeleport")) {
                final IWorld world;
                if (plugin.getConfig().getBoolean("allowWorldTeleport") && args.length == 2) {
                    world = manager.getWorld(args[1]);
                    if (world == null) {
                        player.sendMessage(C("NotPlotWorld"));
                        return true;
                    }
                    if (!manager.isPlotWorld(world)) {
                        player.sendMessage(C("NotPlotWorld"));
                        return true;
                    }
                } else {
                    world = player.getWorld();
                }

                // Guard the spiral search against a partially-loaded plotworld.
                // isPlotWorld(world) above only checks the PlotMapInfo map; the
                // gen-manager map is populated separately (WorldInitEvent /
                // WorldLoadEvent). Right after `/mv create plots normal -g
                // PlotMe`, there is a window where the world is "a plot world"
                // per the config / PlotMapInfo but no gen manager has been
                // registered yet, which causes an NPE inside the async
                // isPlotAvailable -> getPlotTopLoc path. Bail early with a
                // friendly message instead of crashing.
                if (manager.getGenManager(world) == null) {
                    player.sendMessage(C("MsgNoPlotWorldSetup"));
                    return true;
                }

                int playerLimit = getPlotLimit(player);

                int plotsOwned = manager.getOwnedPlotCount(player.getUniqueId(), world);

                if (playerLimit != -1 && plotsOwned >= playerLimit && !player.hasPermission("PlotMe.admin")) {
                    player.sendMessage(C("MsgAlreadyReachedMaxPlots", plotsOwned,playerLimit));
                    return true;
                }
                final PlotMapInfo pmi = manager.getMap(world);
                final int spiralMax = Math.max(1, plugin.getConfig().getInt("autoSpiralMax", 50));
                final UUID uuid = player.getUniqueId();
                if (!PENDING.add(uuid)) {
                    return true; // a search for this player is already running
                }
                // Search off the main thread, then claim on it: the limit, the payment and the
                // claim are checked again there, so two quick /plotme auto can't both go through.
                serverBridge.runTaskAsynchronously(new Runnable() {
                    @Override public void run() {
                        try {
                            search();
                        } catch (RuntimeException e) {
                            PENDING.remove(uuid); // never leave the player locked out of /plotme auto
                            throw e;
                        }
                    }

                    private void search() {
                        PlotId found = null;
                        loop:
                        for (int i = 0; i <= spiralMax; i++) {
                            for (int x = -i; x <= i; x++) {
                                for (int z = -i; z <= i; z++) {
                                    if (Math.max(Math.abs(x), Math.abs(z)) != i) {
                                        continue; // inner rings were checked already
                                    }
                                    PlotId id = new PlotId(x, z);
                                    if (manager.isPlotAvailable(id, world)) {
                                        found = id;
                                        break loop;
                                    }
                                }
                            }
                        }
                        final PlotId id = found;
                        plugin.getServerBridge().runTask(new Runnable() {
                            @Override public void run() {
                                try {
                                    claim(player, world, pmi, id);
                                } finally {
                                    PENDING.remove(uuid);
                                }
                            }
                        });
                    }
                });
            } else {
                player.sendMessage(C("NotPlotWorld"));
            }
        } else {
            return false;
        }
        return true;
    }

    /** Players whose auto search is still running. */
    private static final java.util.Set<UUID> PENDING = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Main thread: re-check everything for the plot the search found, charge, claim, teleport. */
    private void claim(IPlayer player, IWorld world, PlotMapInfo pmi, PlotId id) {
        if (id == null || !manager.isPlotAvailable(id, world)) {
            player.sendMessage(C("MsgNoFreePlot"));
            return;
        }
        int limit = getPlotLimit(player);
        if (limit != -1 && manager.getOwnedPlotCount(player.getUniqueId(), world) >= limit
                && !player.hasPermission("PlotMe.admin")) {
            player.sendMessage(C("MsgAlreadyReachedMaxPlots", manager.getOwnedPlotCount(player.getUniqueId(), world), limit));
            return;
        }
        PlotCreateEvent event = new PlotCreateEvent(id, player);
        plugin.getEventBus().post(event);
        if (event.isCancelled()) {
            return;
        }
        if (manager.isEconomyEnabled(world)) {
            double price = pmi.getClaimPrice();
            if (!serverBridge.has(player, price)) {
                player.sendMessage("§cYou do not have enough money to buy this plot");
                return;
            }
            EconomyResponse er = serverBridge.withdrawPlayer(player, price);
            if (!er.transactionSuccess()) {
                player.sendMessage("§c" + er.errorMessage);
                return;
            }
        }
        manager.createPlot(id, world, player.getName(), player.getUniqueId(), pmi);
        com.worldcretornica.plotme_core.api.Location home = manager.getPlotHome(id, world);
        if (home != null) {
            player.teleport(home, plugin);
        }
        player.sendMessage(C("MsgThisPlotYours") + " " + C("WordUse") + " §b/plotme home§r" + " " + C("MsgToGetToIt"));
    }

    @Override
    public String getUsage() {
        return C("CmdAutoUsage");
    }

}