package com.worldcretornica.plotme_core.bukkit.listener;

import com.worldcretornica.plotme_core.PermissionNames;
import com.worldcretornica.plotme_core.Plot;
import com.worldcretornica.plotme_core.PlotId;
import com.worldcretornica.plotme_core.PlotMapInfo;
import com.worldcretornica.plotme_core.PlotMeCoreManager;
import com.worldcretornica.plotme_core.PlotMe_Core;
import com.worldcretornica.plotme_core.api.IEntity;
import com.worldcretornica.plotme_core.api.IPlayer;
import com.worldcretornica.plotme_core.api.Location;
import com.worldcretornica.plotme_core.api.event.PlotWorldLoadEvent;
import com.worldcretornica.plotme_core.api.event.eventbus.Subscribe;
import com.worldcretornica.plotme_core.bukkit.BukkitUtil;
import com.worldcretornica.plotme_core.bukkit.PlotMe_CorePlugin;
import com.worldcretornica.plotme_core.bukkit.api.BukkitEntity;
import com.worldcretornica.plotme_core.bukkit.api.BukkitPlayer;
import com.worldcretornica.plotme_core.bukkit.api.BukkitWorld;
import com.worldcretornica.plotme_core.flag.StandardFlags;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.WeatherType;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFormEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.metadata.MetadataValue;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Level;

public class BukkitPlotListener implements Listener {

    private final PlotMe_Core api;
    private final PlotMe_CorePlugin plugin;
    private final PlotMeCoreManager manager;

    public BukkitPlotListener(PlotMe_CorePlugin plotMeCorePlugin) {
        api = plotMeCorePlugin.getAPI();
        this.plugin = plotMeCorePlugin;
        manager = PlotMeCoreManager.getInstance();
    }

    /** What a player may do on a plot: build, nothing, or wait (the plot is being cleared). */
    private enum Access { OK, DENIED, LOCKED }

    /**
     * The one access rule for every protection handler: admins with buildanywhere and the owner
     * always; members unless they are TRUSTED and the owner is offline; locked plots block
     * members; roads (plot == null) block everyone.
     */
    private Access access(Player player, Plot plot) {
        if (player.hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
            return Access.OK;
        }
        if (plot == null) {
            return Access.DENIED;
        }
        if (plot.getOwnerId().equals(player.getUniqueId())) {
            return Access.OK;
        }
        Optional<Plot.AccessLevel> member = plot.isMember(player.getUniqueId());
        if (member.isEmpty()) {
            return Access.DENIED;
        }
        if (member.get() == Plot.AccessLevel.TRUSTED && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
            return Access.DENIED;
        }
        return api.isPlotLocked(plot.getWorld(), plot.getId()) ? Access.LOCKED : Access.OK;
    }

    /**
     * Cancels {@code event} and tells the player why when they may not build at {@code at}
     * (a merged road strip counts as its group's plot). Returns true when it cancelled.
     */
    private boolean denyBuild(Player player, org.bukkit.Location at, Cancellable event) {
        Location location = BukkitUtil.adapt(at);
        if (!manager.isPlotWorld(location)) {
            return false;
        }
        Access access = access(player, manager.getPlotOrMergedRoad(location));
        if (access == Access.OK) {
            return false;
        }
        player.sendMessage(api.C(access == Access.LOCKED ? "PlotLocked" : "CannotBuild"));
        event.setCancelled(true);
        return true;
    }

    /** The player behind a hit: the attacker itself, or whoever shot the projectile. */
    private static Player attacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }

    /**
     * True when two blocks belong to the same unlocked plot area: the same plot, or two parts
     * (plots or merged road strips) of one merged group. Roads belong to nobody.
     */
    private boolean sameArea(org.bukkit.Location a, org.bukkit.Location b) {
        Plot pa = manager.getPlotOrMergedRoad(BukkitUtil.adapt(a));
        if (pa == null || api.isPlotLocked(pa.getWorld(), pa.getId())) {
            return false;
        }
        Plot pb = manager.getPlotOrMergedRoad(BukkitUtil.adapt(b));
        if (pb == null) {
            return false;
        }
        return pa == pb || (!pa.getMergedWith().isEmpty() && manager.getMergedCluster(pa).contains(pb));
    }

    /** Plot id at a block, or null on roads and outside plot worlds. */
    private PlotId idAt(org.bukkit.Location at) {
        return manager.getPlotId(BukkitUtil.adapt(at));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        IPlayer player = plugin.wrapPlayer(event.getPlayer());
        org.bukkit.Location bloc = event.getBlock().getLocation();
        Location location = BukkitUtil.adapt(bloc);

        if (manager.isPlotWorld(location)) {
            if (player.hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
                return;
            }
            // getPlotOrMergedRoad: a block on a merge-filled road strip
            // resolves to the cluster's plot, so the cluster owner can build
            // on the now-visually-attached road. Unclaimed/non-merged road
            // still returns null → CannotBuild, preserving original behaviour.
            Plot plot = manager.getPlotOrMergedRoad(location);
            if (plot == null) {
                player.sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            } else {
                if (plot.getOwnerId().equals(player.getUniqueId())) {
                    return;
                }
                Optional<Plot.AccessLevel> member = plot.isMember(player.getUniqueId());
                if (member.isPresent()) {
                    if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                        player.sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                        return;
                    } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                        player.sendMessage(api.C("PlotLocked"));
                        event.setCancelled(true);
                    }
                    if (plot.getExpiredDate() != null) {
                        // Day-granularity is sufficient for expiry resets, skip the write
                        // if today's reset would land on the same day already stored.
                        LocalDate expired = plot.getExpiredDate();
                        LocalDate target = LocalDate.now().plusDays(manager.getMap(player).getDaysToExpiration());
                        if (!expired.equals(target)) {
                            plot.resetExpire(manager.getMap(player).getDaysToExpiration());
                            plugin.getAPI().getSqlManager().savePlot(plot);
                        }
                    }
                } else {
                    player.sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockPlaceEvent event) {
        IPlayer player = plugin.wrapPlayer(event.getPlayer());
        Location location = BukkitUtil.adapt(event.getBlockPlaced().getLocation());

        if (player.hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
            return;
        }
        if (manager.isPlotWorld(location)) {
            // See onBlockBreak: merge-filled road strips resolve to the
            // cluster's plot so the owner can keep building on them.
            Plot plot = manager.getPlotOrMergedRoad(location);
            if (plot == null) {
                player.sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            } else {
                if (plot.getOwnerId().equals(player.getUniqueId())) {
                    return;
                }
                Optional<Plot.AccessLevel> member = plot.isMember(player.getUniqueId());
                if (member.isPresent()) {
                    if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                        player.sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                        return;
                    } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                        player.sendMessage(api.C("PlotLocked"));
                        event.setCancelled(true);
                    }
                    if (plot.getExpiredDate() != null) {
                        // Day-granularity is sufficient for expiry resets, skip the write
                        // if today's reset would land on the same day already stored.
                        LocalDate expired = plot.getExpiredDate();
                        LocalDate target = LocalDate.now().plusDays(manager.getMap(player).getDaysToExpiration());
                        if (!expired.equals(target)) {
                            plot.resetExpire(manager.getMap(player).getDaysToExpiration());
                            plugin.getAPI().getSqlManager().savePlot(plot);
                        }
                    }
                } else {
                    player.sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmptyEvent(PlayerBucketEmptyEvent event) {
        IPlayer player = plugin.wrapPlayer(event.getPlayer());
        Location location = BukkitUtil.adapt(event.getBlockClicked().getLocation());

        if (player.hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
            return;
        }
        if (manager.isPlotWorld(location)) {
            Plot plot = manager.getPlot(BukkitUtil.adapt(event.getBlock().getLocation()));
            if (plot == null) {
                player.sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            } else {
                if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                    return;
                }
                Optional<Plot.AccessLevel> member = plot.isMember(player.getUniqueId());
                if (member.isPresent()) {
                    if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                        player.sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                    } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                        player.sendMessage(api.C("PlotLocked"));
                        event.setCancelled(true);
                    }
                } else {
                    player.sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFillEvent(PlayerBucketFillEvent event) {
        IPlayer player = plugin.wrapPlayer(event.getPlayer());
        Location location = BukkitUtil.adapt(event.getBlockClicked().getLocation());

        if (player.hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
            return;
        }
        if (manager.isPlotWorld(location)) {
            Plot plot = manager.getPlot(location);

            if (plot == null) {
                player.sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            } else {
                if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                    return;
                }
                Optional<Plot.AccessLevel> member = plot.isMember(player.getUniqueId());
                if (member.isPresent()) {
                    if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                        player.sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                    } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                        player.sendMessage(api.C("PlotLocked"));
                        event.setCancelled(true);
                    }
                } else {
                    player.sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            }
        }
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        Player player = event.getPlayer();
        Location location = BukkitUtil.adapt(block.getLocation());
        if (!manager.isPlotWorld(location)) {
            return;
        }
        Plot plot = manager.getPlotOrMergedRoad(location);
        if (access(player, plot) == Access.OK) {
            return;
        }
        if (plot == null) {
            player.sendMessage(api.C("CannotBuild"));
            event.setCancelled(true);
            return;
        }
        // Visitors may look around, open doors and press buttons. They may not trample crops,
        // open containers, use protected blocks or use prevented items (spawn eggs, bone meal...).
        PlotMapInfo pmi = manager.getMap(location);
        if (event.getAction() == org.bukkit.event.block.Action.PHYSICAL) {
            Material stepped = block.getType();
            if (stepped == Material.FARMLAND || stepped == Material.TURTLE_EGG
                    || (pmi != null && pmi.isProtectedBlock(stepped))) {
                event.setCancelled(true);
            }
            return;
        }
        Material type = block.getType();
        boolean protectedBlock = (pmi != null && pmi.isProtectedBlock(type))
                || block.getState(false) instanceof org.bukkit.inventory.InventoryHolder;
        if (protectedBlock && !player.hasPermission("plotme.unblock." + type.name())) {
            player.sendMessage(api.C("CannotBuild"));
            event.setCancelled(true);
            return;
        }
        org.bukkit.inventory.ItemStack item = event.getItem();
        if (item != null) {
            Material used = item.getType();
            boolean prevented = (pmi != null && pmi.isPreventedItem(used)) || used.name().endsWith("_SPAWN_EGG");
            if (prevented && !player.hasPermission("plotme.unblock." + used.name())) {
                player.sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockSpread(BlockSpreadEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());

        if (manager.isPlotWorld(location)) {
            PlotId id = manager.getPlotId(location);

            if (id == null) {
                event.setCancelled(true);
                return;
            }
            if (api.isPlotLocked(location.getWorld(), id)) {
                event.setCancelled(true);
                return;
            }
            // Fire spread is its own per-plot toggle. We treat any spread
            // of FIRE blocks as "fire spread" for flag purposes; cancelling
            // here stops fire from creeping across the plot.
            if (event.getNewState() != null && event.getNewState().getType() == Material.FIRE) {
                Plot plot = manager.getPlot(location);
                if (plot != null && !plot.getFlagValue(StandardFlags.FIRE_SPREAD)) {
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockForm(BlockFormEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());

        if (manager.isPlotWorld(location)) {
            PlotId id = manager.getPlotId(location);

            if (id == null) {
                event.setCancelled(true);
            } else {
                event.setCancelled(api.isPlotLocked(location.getWorld(), id));

            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDamage(BlockDamageEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());

        if (manager.isPlotWorld(location)) {
            PlotId id = manager.getPlotId(location);

            if (id == null) {
                event.setCancelled(true);
            } else {
                event.setCancelled(api.isPlotLocked(location.getWorld(), id));

            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockFade(BlockFadeEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());

        if (manager.isPlotWorld(location)) {
            PlotId id = manager.getPlotId(location);

            if (id == null) {
                event.setCancelled(true);
            } else {
                event.setCancelled(api.isPlotLocked(location.getWorld(), id));

            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockFromTo(BlockFromToEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());
        if (manager.isPlotWorld(location)) {
            if (!sameArea(event.getBlock().getLocation(), event.getToBlock().getLocation())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockGrow(BlockGrowEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());

        if (manager.isPlotWorld(location)) {
            PlotId id = manager.getPlotId(location);

            if (id == null) {
                event.setCancelled(true);
            } else {
                event.setCancelled(api.isPlotLocked(location.getWorld(), id));
            }
        }
    }

    /**
     * True when every moved block and the spot it lands on stay in the piston's own plot area
     * (and, on extend, the spot the head pushes into). Retract directions differ between sticky
     * and plain pistons, so the head is only checked on extend.
     */
    private boolean pistonStaysHome(Block piston, List<Block> moved, BlockFace direction, boolean extend) {
        org.bukkit.Location home = piston.getLocation();
        if (extend && !sameArea(home, piston.getRelative(direction).getLocation())) {
            return false;
        }
        for (Block block : moved) {
            if (!sameArea(home, block.getLocation()) || !sameArea(home, block.getRelative(direction).getLocation())) {
                return false;
            }
        }
        return manager.getPlotOrMergedRoad(BukkitUtil.adapt(home)) != null;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockPistonExtend(BlockPistonExtendEvent event) {
        if (manager.isPlotWorld(BukkitUtil.adapt(event.getBlock().getWorld()))
                && !pistonStaysHome(event.getBlock(), event.getBlocks(), event.getDirection(), true)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockPistonRetract(BlockPistonRetractEvent event) {
        if (manager.isPlotWorld(BukkitUtil.adapt(event.getBlock().getWorld()))
                && !pistonStaysHome(event.getBlock(), event.getBlocks(), event.getDirection(), false)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        if (!manager.isPlotWorld(BukkitUtil.adapt(event.getWorld()))) {
            return;
        }
        org.bukkit.Location home = event.getLocation();
        if (manager.getPlotOrMergedRoad(BukkitUtil.adapt(home)) == null) {
            event.setCancelled(true);
            return;
        }
        event.getBlocks().removeIf(state -> !sameArea(home, state.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        explode(event.getLocation(), event.blockList(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        explode(event.getBlock().getLocation(), event.blockList(), event);
    }

    private void explode(org.bukkit.Location origin, List<Block> blocks, Cancellable event) {
        Location location = BukkitUtil.adapt(origin);
        if (!manager.isPlotWorld(location)) {
            return;
        }
        PlotMapInfo pmi = manager.getMap(location);
        Plot plot = manager.getPlot(location);
        if ((pmi != null && pmi.isDisableExplosion()) || plot == null || !plot.getFlagValue(StandardFlags.EXPLOSION)) {
            event.setCancelled(true);
            return;
        }
        blocks.removeIf(block -> !sameArea(origin, block.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockIgnite(BlockIgniteEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());
        if (event.getIgnitingEntity() == null) {
            // lava, dispensers, lightning: only ever inside one plot
            if (manager.isPlotWorld(location)) {
                PlotMapInfo pmi = manager.getMap(location);
                PlotId to = manager.getPlotId(location);
                PlotId from = event.getIgnitingBlock() == null ? to : idAt(event.getIgnitingBlock().getLocation());
                if ((pmi != null && pmi.isDisableIgnition()) || to == null || !to.equals(from)) {
                    event.setCancelled(true);
                }
            }
            return;
        }

        PlotMapInfo pmi = manager.getMap(location);

        if (pmi != null) {
            if (pmi.isDisableIgnition()) {
                event.setCancelled(true);
            } else {
                Plot plot = manager.getPlot(location);
                if (plot == null) {
                    event.setCancelled(true);
                } else {
                    if (event.getPlayer() != null && plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                        return;
                    }
                    Optional<Plot.AccessLevel> member = plot.isMember(event.getIgnitingEntity().getUniqueId());
                    if (member.isPresent()) {
                        if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                            event.setCancelled(true);
                        } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                            event.setCancelled(true);
                        }
                    } else {
                        event.setCancelled(true);
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent event) {
        IPlayer player = plugin.wrapPlayer(event.getPlayer());
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());

        if (manager.isPlotWorld(location.getWorld())) {
            if (player.hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
                return;
            }

            Plot plot = manager.getPlot(location);

            if (plot == null) {
                player.sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            } else {
                if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                    return;
                }
                Optional<Plot.AccessLevel> member = plot.isMember(player.getUniqueId());
                if (member.isPresent()) {
                    if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                        player.sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                    } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                        player.sendMessage(api.C("PlotLocked"));
                        event.setCancelled(true);
                    }
                } else {
                    player.sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            }
        }

    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onHangingBreakByEntity(HangingBreakByEntityEvent event) {
        Player player = attacker(event.getRemover());
        if (player != null) {
            denyBuild(player, event.getEntity().getLocation(), event);
        } else if (manager.isPlotWorld(BukkitUtil.adapt(event.getEntity().getLocation()))) {
            event.setCancelled(true); // mobs, explosions and stray arrows don't break frames
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        Location location = BukkitUtil.adapt(event.getRightClicked().getLocation());
        if (manager.isPlotWorld(location)) {
            //Citizens Support
            if (event.getRightClicked().hasMetadata("NPC") && event.getRightClicked().getMetadata("NPC").get(0).asBoolean()) {
                return;
            }

            Plot plot = manager.getPlot(location);

            if (plot == null) {
                if (!event.getPlayer().hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
                    event.getPlayer().sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            } else {
                if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                    return;
                }
                if (!event.getPlayer().hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
                    Optional<Plot.AccessLevel> member = plot.isMember(event.getPlayer().getUniqueId());
                    if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                        return;
                    }
                    if (member.isPresent()) {
                        if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                            event.getPlayer().sendMessage(api.C("CannotBuild"));
                            event.setCancelled(true);
                        } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                            event.getPlayer().sendMessage(api.C("PlotLocked"));
                            event.setCancelled(true);
                        }
                    } else {
                        event.getPlayer().sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunchEvent(ProjectileLaunchEvent event) {
        if (event.getEntity().getShooter() instanceof Player shooter) {
            PlotMapInfo pmi = manager.getMap(BukkitUtil.adapt(event.getEntity().getWorld()));
            if (pmi != null && !pmi.canUseProjectiles()) {
                shooter.sendMessage(api.C("ErrCannotUseProjectiles"));
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        Location location = BukkitUtil.adapt(event.getLocation());

        if (!manager.isPlotWorld(location)) {
            return;
        }

        // Spawns on the road (not inside any plot) keep the old behaviour:
        // unconditionally cancelled. Roads aren't owned by anyone so we
        // can't consult flags there.
        Plot plot = manager.getPlot(location);
        if (plot == null) {
            event.setCancelled(true);
            return;
        }

        // Spawner / spawn-egg / breeding / etc. -- treat as player intent
        // and let it through regardless of flags. We only police the
        // *natural* spawn categories that floods the plot with mobs.
        switch (event.getSpawnReason()) {
            case SPAWNER:
            case SPAWNER_EGG:
            case BREEDING:
            case EGG:
            case CUSTOM:
            case BUILD_IRONGOLEM:
            case BUILD_SNOWMAN:
            case BUILD_WITHER:
            case DISPENSE_EGG:
            case CURED:
            case SLIME_SPLIT:
            case TRAP:
            case SHOULDER_ENTITY:
                return;
            default:
                break;
        }

        // Master switch first; if mob-spawning is off, nothing natural spawns.
        if (!plot.getFlagValue(StandardFlags.MOB_SPAWNING)) {
            event.setCancelled(true);
            return;
        }

        // Then the more specific monster/animal toggles.
        if (event.getEntity() instanceof Monster) {
            if (!plot.getFlagValue(StandardFlags.MONSTER_SPAWNING)) {
                event.setCancelled(true);
            }
        } else if (event.getEntity() instanceof Animals) {
            if (!plot.getFlagValue(StandardFlags.ANIMAL_SPAWNING)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        Location loc = BukkitUtil.adapt(event.getEntity().getLocation());
        if (!manager.isPlotWorld(loc) || event.getEntity() instanceof Monster) {
            return; // you can always kill the zombie that wandered in
        }
        if (!(event instanceof EntityDamageByEntityEvent byEntity)) {
            return;
        }
        Entity damager = byEntity.getDamager();
        Player attacker = attacker(damager);
        if (event.getEntity() instanceof Player) {
            Plot plot = manager.getPlot(loc);
            if (damager instanceof Monster) {
                if (plot != null && !plot.getFlagValue(StandardFlags.HOSTILE_MOB_ATTACK)) {
                    event.setCancelled(true);
                }
                return;
            }
            if (attacker == null) {
                return;
            }
            // PvP: never on roads, and only where the victim's plot allows it.
            Plot attackerPlot = manager.getPlot(BukkitUtil.adapt(attacker.getLocation()));
            if (plot == null || attackerPlot == null || !plot.getFlagValue(StandardFlags.PVP)) {
                event.setCancelled(true);
            }
            return;
        }
        // Armor stands, pets, villagers, item frames...: only people who may build there.
        if (attacker != null && access(attacker, manager.getPlotOrMergedRoad(loc)) != Access.OK) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        Player player = attacker(event.getAttacker());
        if (player != null) {
            denyBuild(player, event.getVehicle().getLocation(), event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        Player player = attacker(event.getAttacker());
        if (player != null) {
            denyBuild(player, event.getVehicle().getLocation(), event);
        }
    }

    /** Armor stands, boats, minecarts, end crystals. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPlace(EntityPlaceEvent event) {
        if (event.getPlayer() != null) {
            denyBuild(event.getPlayer(), event.getEntity().getLocation(), event);
        }
    }

    /** A dispenser only fires into its own plot (no lava, water or fire on the road or next door). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent event) {
        Block block = event.getBlock();
        if (!manager.isPlotWorld(BukkitUtil.adapt(block.getLocation()))) {
            return;
        }
        if (block.getBlockData() instanceof org.bukkit.block.data.Directional directional) {
            if (!sameArea(block.getLocation(), block.getRelative(directional.getFacing()).getLocation())) {
                event.setCancelled(true);
            }
        }
    }

    // ------------------------------------------------------------------
    // Per-plot flag handlers below. These are deliberately small and
    // self-contained so individual flags can be disabled/edited without
    // touching the rest of the listener.
    // ------------------------------------------------------------------

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBurn(BlockBurnEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());
        if (!manager.isPlotWorld(location)) {
            return;
        }
        Plot plot = manager.getPlot(location);
        if (plot == null) {
            // Outside any plot (road) -- preserve the same "no burning" road
            // semantics block-spread already enforces.
            event.setCancelled(true);
            return;
        }
        if (!plot.getFlagValue(StandardFlags.BLOCK_BURN)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent event) {
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());
        if (!manager.isPlotWorld(location)) {
            return;
        }
        Plot plot = manager.getPlot(location);
        if (plot == null) {
            return; // road leaves can still decay
        }
        if (!plot.getFlagValue(StandardFlags.LEAF_DECAY)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerDropItem(PlayerDropItemEvent event) {
        Location location = BukkitUtil.adapt(event.getItemDrop().getLocation());
        if (!manager.isPlotWorld(location)) {
            return;
        }
        Plot plot = manager.getPlot(location);
        if (plot == null) {
            return;
        }
        // Owner is exempt; their own plot rules don't lock them out.
        if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
            return;
        }
        if (!plot.getFlagValue(StandardFlags.ITEM_DROP)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(api.C("CannotBuild"));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPickupItem(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        Player player = (Player) event.getEntity();
        Location location = BukkitUtil.adapt(event.getItem().getLocation());
        if (!manager.isPlotWorld(location)) {
            return;
        }
        Plot plot = manager.getPlot(location);
        if (plot == null) {
            return;
        }
        if (plot.getOwnerId().equals(player.getUniqueId())) {
            return;
        }
        if (!plot.getFlagValue(StandardFlags.ITEM_PICKUP)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerToggleFlight(PlayerToggleFlightEvent event) {
        // We only police the moment a player tries to *enter* flight.
        // Letting them land is fine.
        if (!event.isFlying()) {
            return;
        }
        Player player = event.getPlayer();
        // Creative / spectator can always fly -- the flag is about giving
        // survival players flight on plots that allow it.
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }
        Location location = BukkitUtil.adapt(player.getLocation());
        if (!manager.isPlotWorld(location)) {
            return;
        }
        Plot plot = manager.getPlot(location);
        if (plot == null) {
            return;
        }
        if (!plot.getFlagValue(StandardFlags.FLY)) {
            event.setCancelled(true);
        }
    }

    /**
     * Apply per-plot time / weather overrides as the player crosses plot
     * boundaries. We compare the plot under the player's previous block
     * coords to the plot under their new block coords to avoid running on
     * every sub-block movement.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        org.bukkit.Location from = event.getFrom();
        org.bukkit.Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockZ() == to.getBlockZ() && from.getWorld() == to.getWorld()) {
            return; // same column, same plot
        }
        updateTimeAndWeather(event.getPlayer(), to);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        updateTimeAndWeather(event.getPlayer(), event.getTo());
    }

    /**
     * Gives the player the time and weather of the plot at {@code to}. Compares against what was
     * last applied, so a flag changed while standing on the plot shows on the next step.
     */
    private void updateTimeAndWeather(Player player, org.bukkit.Location to) {
        Location target = BukkitUtil.adapt(to);
        Plot plot = manager.isPlotWorld(target) ? manager.getPlot(target) : null;
        String wanted = plot == null ? null
                : plot.getFlagValue(StandardFlags.TIME) + "/" + plot.getFlagValue(StandardFlags.WEATHER);
        if (java.util.Objects.equals(wanted, applied.get(player.getUniqueId()))) {
            return;
        }
        applyTimeAndWeather(player, plot);
    }

    /** The time/weather ("6000/clear") each player was last given by a plot; absent = none. */
    private final Map<UUID, String> applied = new java.util.concurrent.ConcurrentHashMap<>();

    private void applyTimeAndWeather(Player player, Plot plot) {
        if (plot == null || (plot.getFlagValue(StandardFlags.TIME) < 0 && "unset".equals(plot.getFlagValue(StandardFlags.WEATHER)))) {
            if (applied.remove(player.getUniqueId()) != null) {
                resetPlayerOverrides(player);
            }
            return;
        }
        applied.put(player.getUniqueId(), plot.getFlagValue(StandardFlags.TIME) + "/" + plot.getFlagValue(StandardFlags.WEATHER));
        int time = plot.getFlagValue(StandardFlags.TIME);
        if (time < 0) {
            player.resetPlayerTime();
        } else {
            // setPlayerTime(time, false) means "lock the client at this
            // absolute tick of day" rather than offsetting from server time.
            player.setPlayerTime(time, false);
        }
        String weather = plot.getFlagValue(StandardFlags.WEATHER);
        switch (weather) {
            case "clear":
                player.setPlayerWeather(WeatherType.CLEAR);
                break;
            case "rain":
            case "storm":
                player.setPlayerWeather(WeatherType.DOWNFALL);
                break;
            case "unset":
            default:
                player.resetPlayerWeather();
                break;
        }
    }

    private void resetPlayerOverrides(Player player) {
        player.resetPlayerTime();
        player.resetPlayerWeather();
    }

    /**
     * Apply the {@code use-deny} flag: even plot members are forbidden from
     * right-clicking listed block types (think doors / chests / buttons the
     * owner wants to keep private). Runs after the main interact handler so
     * we don't second-guess existing CannotBuild messaging.
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractUseDeny(PlayerInteractEvent event) {
        if (!event.hasBlock() || event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Location location = BukkitUtil.adapt(event.getClickedBlock().getLocation());
        if (!manager.isPlotWorld(location)) {
            return;
        }
        Plot plot = manager.getPlot(location);
        if (plot == null) {
            return;
        }
        // Plot owners and admins are exempt -- the flag is "deny *members*
        // and visitors", not "deny everyone".
        if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
            return;
        }
        if (event.getPlayer().hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
            return;
        }
        java.util.List<String> denied = plot.getFlagValue(StandardFlags.USE_DENY);
        if (denied.isEmpty()) {
            return;
        }
        String materialName = event.getClickedBlock().getType().name();
        for (String entry : denied) {
            if (entry.equalsIgnoreCase(materialName)) {
                event.setCancelled(true);
                event.getPlayer().sendMessage(api.C("CannotBuild"));
                return;
            }
        }
    }

    @EventHandler
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        Location location = BukkitUtil.adapt(event.getRightClicked().getLocation());

        if (manager.isPlotWorld(location)) {
            if (event.getPlayer().hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
                return;
            }

            Plot plot = manager.getPlot(location);

            if (plot == null) {
                event.getPlayer().sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            } else {
                if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                    return;
                }
                Optional<Plot.AccessLevel> member = plot.isMember(event.getPlayer().getUniqueId());
                if (member.isPresent()) {
                    if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                        event.getPlayer().sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                    } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                        event.getPlayer().sendMessage(api.C("PlotLocked"));
                        event.setCancelled(true);
                    }
                } else {
                    event.getPlayer().sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSandCannon(EntityChangeBlockEvent event) {
        BukkitEntity entity = new BukkitEntity(event.getEntity());
        if (!manager.isPlotWorld(entity)) {
            return;
        }
        if (event.getEntity() instanceof FallingBlock) {
            if (event.getTo().equals(Material.AIR)) {
                entity.setMetadata("plotFallBlock", new FixedMetadataValue(plugin, event.getBlock().getLocation()));
            } else {
                List<MetadataValue> values = entity.getMetadata("plotFallBlock");
                if (!values.isEmpty()) {
                    org.bukkit.Location spawn = (org.bukkit.Location) (values.get(0).value());
                    org.bukkit.Location createdNew = event.getBlock().getLocation();
                    if (spawn.getBlockX() != createdNew.getBlockX() || spawn.getBlockZ() != createdNew.getBlockZ()) {
                        event.setCancelled(true);
                    }
                }
            }
        } else if (event.getEntity() instanceof Player player) {
            // stripping logs, tilling, making paths, waxing: building like any other
            denyBuild(player, event.getBlock().getLocation(), event);
        } else if (!sameArea(event.getEntity().getLocation(), event.getBlock().getLocation())) {
            // endermen, withers, ravagers, sheep: never on roads or another plot
            event.setCancelled(true);
        }
    }

    @Subscribe
    public void onPlotWorldLoad(PlotWorldLoadEvent event) {
        api.getLogger().log(Level.INFO, "Done loading {0} plots for world {1}", new Object[]{event.getNbPlots(), event
                .getWorldName()});
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID playerUUID = event.getPlayer().getUniqueId();
        applied.remove(playerUUID);
        refreshExpiry(playerUUID);
        plugin.removePlayer(playerUUID);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();

        if (p != null) {
            manager.UpdatePlayerNameFromId(p.getUniqueId(), p.getName());
            refreshExpiry(p.getUniqueId());
            // If they logged in standing on a plot with time/weather flags
            // set, apply those overrides now -- PlayerMoveEvent won't fire
            // until they actually move.
            Location loc = BukkitUtil.adapt(p.getLocation());
            if (manager.isPlotWorld(loc)) {
                applyTimeAndWeather(p, manager.getPlot(loc));
            }
        }
    }

    /**
     * An owner being on keeps all their plots from expiring: push each plot's expiry date
     * DaysToExpiration days ahead on join and on quit (so a long session counts too).
     */
    private void refreshExpiry(UUID owner) {
        for (Plot plot : api.getSqlManager().getPlayerPlots(owner)) {
            PlotMapInfo pmi = manager.getMap(plot.getWorld());
            if (pmi == null) {
                continue;
            }
            LocalDate before = plot.getExpiredDate();
            plot.resetExpire(pmi.getDaysToExpiration());
            if (!java.util.Objects.equals(before, plot.getExpiredDate())) {
                api.getSqlManager().savePlot(plot);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSignEdit(SignChangeEvent event) {
        IPlayer player = plugin.wrapPlayer(event.getPlayer());
        Location location = BukkitUtil.adapt(event.getBlock().getLocation());

        if (manager.isPlotWorld(location)) {
            if (event.getPlayer().hasPermission(PermissionNames.ADMIN_BUILDANYWHERE)) {
                return;
            }
            Plot plot = manager.getPlot(location);
            if (plot == null) {
                player.sendMessage(api.C("CannotBuild"));
                event.setCancelled(true);
            } else {
                Optional<Plot.AccessLevel> member = plot.isMember(event.getPlayer().getUniqueId());
                if (plot.getOwnerId().equals(event.getPlayer().getUniqueId())) {
                    return;
                }
                if (member.isPresent()) {
                    if (member.get().equals(Plot.AccessLevel.TRUSTED) && !api.getServerBridge().getOfflinePlayer(plot.getOwnerId()).isOnline()) {
                        player.sendMessage(api.C("CannotBuild"));
                        event.setCancelled(true);
                    } else if (api.isPlotLocked(plot.getWorld(), plot.getId())) {
                        player.sendMessage(api.C("PlotLocked"));
                        event.setCancelled(true);
                    }
                } else {
                    player.sendMessage(api.C("CannotBuild"));
                    event.setCancelled(true);
                }
            }
        }
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (event.getMessage().equalsIgnoreCase("/reload") || event.getMessage().equalsIgnoreCase("reload")) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cPlotMe disabled /reload to prevent errors from occurring.");
        }
    }

    @EventHandler
    public void onCommand(ServerCommandEvent event) {
        if (event.getCommand().equalsIgnoreCase("/reload") || event.getCommand().equalsIgnoreCase("reload")) {
            event.setCommand("");
            event.getSender().sendMessage("§cPlotMe disabled /reload to prevent errors from occurring.");
        }
    }
}
