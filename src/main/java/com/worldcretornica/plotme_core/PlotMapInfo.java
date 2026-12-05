package com.worldcretornica.plotme_core;

import com.worldcretornica.configuration.ConfigAccessor;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

public class PlotMapInfo {

    private final ConfigurationSection config;
    private final ConfigAccessor configFile;

    public PlotMapInfo(ConfigAccessor config, String world) {
        this.configFile = config;
        this.config = config.getConfig().getConfigurationSection("worlds." + world);
    }

    private List<String> getProtectedBlocks() {
        return config.getStringList("ProtectedBlocks");
    }

    public boolean isProtectedBlock(Material material) {
        return matchesAny(material, getProtectedBlocks());
    }

    private List<String> getPreventedItems() {
        return config.getStringList("PreventedItems");
    }

    public boolean isPreventedItem(Material material) {
        return matchesAny(material, getPreventedItems());
    }

    /**
     * Config entries may be material names (CHEST) or the pre-1.13 numeric ids the default
     * config still uses (54, '351:15'); a legacy id covers every modern block it became.
     */
    private static boolean matchesAny(Material material, List<String> entries) {
        if (material == null) {
            return false;
        }
        String name = material.name();
        for (String raw : entries) {
            String entry = raw.trim().toUpperCase(Locale.ROOT);
            if (entry.equals(name)) {
                return true;
            }
            Predicate<String> legacy = LEGACY.get(entry);
            if (legacy != null && legacy.test(name)) {
                return true;
            }
        }
        return false;
    }

    private static final Map<String, Predicate<String>> LEGACY = new HashMap<>();

    private static void legacy(Predicate<String> match, String... ids) {
        for (String id : ids) {
            LEGACY.put(id, match);
        }
    }

    static {
        legacy(n -> n.equals("CHEST"), "54");
        legacy(n -> n.equals("TRAPPED_CHEST"), "146");
        legacy(n -> n.equals("ENDER_CHEST"), "130");
        legacy(n -> n.equals("FURNACE") || n.equals("BLAST_FURNACE") || n.equals("SMOKER"), "61", "62");
        legacy(n -> n.equals("DISPENSER"), "23");
        legacy(n -> n.equals("DROPPER"), "158");
        legacy(n -> n.equals("HOPPER"), "154");
        legacy(n -> n.equals("NOTE_BLOCK"), "25");
        legacy(n -> n.equals("JUKEBOX"), "84");
        legacy(n -> n.equals("REPEATER"), "93", "94", "356");
        legacy(n -> n.equals("COMPARATOR"), "149", "150", "404");
        legacy(n -> n.endsWith("_BED"), "26", "355");
        legacy(n -> n.equals("BREWING_STAND"), "117", "379");
        legacy(n -> n.endsWith("CAULDRON"), "118", "380");
        legacy(n -> n.equals("END_PORTAL_FRAME"), "120");
        legacy(n -> n.equals("BEACON"), "138");
        legacy(n -> n.equals("FLOWER_POT") || n.startsWith("POTTED_"), "140", "390");
        legacy(n -> n.endsWith("ANVIL"), "145");
        legacy(n -> n.equals("BONE_MEAL"), "351:15");
        legacy(n -> n.equals("FLINT_AND_STEEL"), "259");
        legacy(n -> n.equals("FIRE_CHARGE"), "385");
        legacy(n -> n.equals("MINECART"), "328");
        legacy(n -> n.equals("CHEST_MINECART"), "342");
        legacy(n -> n.equals("FURNACE_MINECART"), "343");
        legacy(n -> n.equals("TNT_MINECART"), "407");
        legacy(n -> n.equals("HOPPER_MINECART"), "408");
        legacy(n -> n.endsWith("_BOAT") || n.endsWith("_RAFT"), "333");
        legacy(n -> n.equals("PAINTING"), "321");
        legacy(n -> n.endsWith("_SPAWN_EGG"), "383");
    }

    public int getDaysToExpiration() {
        return config.getInt("DaysToExpiration");
    }

    public void setDaysToExpiration(int daysToExpiration) {
        config.set("DaysToExpiration", daysToExpiration);
        configFile.saveConfig();
    }

    private ConfigurationSection getEconomySection() {
        return config.getConfigurationSection("economy");
    }

    /**
     * Returns whether or not this world can use economy features.
     *
     * @return true if this world can use economy features, false otherwise
     */
    public boolean canUseEconomy() {
        return getEconomySection().getBoolean("UseEconomy");
    }

    /**
     * Sets if this world can use economy features.
     *
     * @param useEconomy true if this world can use economy features, false otherwise
     */
    public void setUseEconomy(boolean useEconomy) {
        getEconomySection().set("UseEconomy", useEconomy);
        configFile.saveConfig();
    }

    public boolean hasPlotEnterAnnouncement() {
        return config.getBoolean("PlotEnterAnnouncement");
    }

    public void setPlotEnterAnnouncement(boolean announce) {
        config.set("PlotEnterAnnouncement", announce);
        configFile.saveConfig();
    }

    public boolean canUseProjectiles() {
        return config.getBoolean("Projectiles");
    }

    public void setUseProjectiles(boolean allowed) {
        config.set("Projectiles", allowed);
        configFile.saveConfig();
    }

    public boolean isCanPutOnSale() {
        return getEconomySection().getBoolean("CanPutOnSale");
    }

    public void setCanPutOnSale(boolean canPutOnSale) {
        getEconomySection().set("CanPutOnSale", canPutOnSale);
        configFile.saveConfig();
    }

    public double getClaimPrice() {
        return getEconomySection().getDouble("ClaimPrice");
    }

    public void setClaimPrice(double claimPrice) {
        getEconomySection().set("ClaimPrice", claimPrice);
        configFile.saveConfig();
    }

    public double getClearPrice() {
        return getEconomySection().getDouble("ClearPrice");
    }

    public void setClearPrice(double clearPrice) {
        getEconomySection().set("ClearPrice", clearPrice);
        configFile.saveConfig();
    }

    public double getAddPlayerPrice() {
        return getEconomySection().getDouble("AddPlayerPrice");
    }

    public void setAddPlayerPrice(double addPlayerPrice) {
        getEconomySection().set("AddPlayerPrice", addPlayerPrice);
        configFile.saveConfig();
    }

    public double getDenyPlayerPrice() {
        return getEconomySection().getDouble("DenyPlayerPrice");
    }

    public void setDenyPlayerPrice(double denyPlayerPrice) {
        getEconomySection().set("DenyPlayerPrice", denyPlayerPrice);
        configFile.saveConfig();
    }

    public double getRemovePlayerPrice() {
        return getEconomySection().getDouble("RemovePlayerPrice");
    }

    public void setRemovePlayerPrice(double removePlayerPrice) {
        getEconomySection().set("RemovePlayerPrice", removePlayerPrice);
        configFile.saveConfig();
    }

    public double getUndenyPlayerPrice() {
        return getEconomySection().getDouble("UndenyPlayerPrice");
    }

    public void setUndenyPlayerPrice(double undenyPlayerPrice) {
        getEconomySection().set("UndenyPlayerPrice", undenyPlayerPrice);
        configFile.saveConfig();
    }

    public double getPlotHomePrice() {
        return getEconomySection().getDouble("PlotHomePrice");
    }

    public void setPlotHomePrice(double plotHomePrice) {
        getEconomySection().set("PlotHomePrice", plotHomePrice);
        configFile.saveConfig();
    }

    public double getSellToPlayerPrice() {
        return getEconomySection().getDouble("SellToPlayerPrice");
    }

    public void setSellToPlayerPrice(double sellToPlayerPrice) {
        getEconomySection().set("SellToPlayerPrice", sellToPlayerPrice);
        configFile.saveConfig();
    }

    public double getBiomeChangePrice() {
        return getEconomySection().getDouble("BiomeChangePrice");
    }

    public void setBiomeChangePrice(double biomeChangePrice) {
        getEconomySection().set("BiomeChangePrice", biomeChangePrice);
        configFile.saveConfig();
    }

    public double getProtectPrice() {
        return getEconomySection().getDouble("ProtectPrice");
    }

    public void setProtectPrice(double protectPrice) {
        getEconomySection().set("ProtectPrice", protectPrice);
        configFile.saveConfig();
    }

    public double getDisposePrice() {
        return getEconomySection().getDouble("DisposePrice");
    }

    public void setDisposePrice(double disposePrice) {
        getEconomySection().set("DisposePrice", disposePrice);
        configFile.saveConfig();
    }

    public boolean isAutoLinkPlots() {
        return config.getBoolean("AutoLinkPlots");
    }

    public void setAutoLinkPlots(boolean autoLinkPlots) {
        config.set("AutoLinkPlots", autoLinkPlots);
        configFile.saveConfig();
    }

    public boolean isDisableExplosion() {
        return config.getBoolean("DisableExplosion");
    }

    public void setDisableExplosion(boolean disableExplosion) {
        config.set("DisableExplosion", disableExplosion);
        configFile.saveConfig();
    }

    public boolean isDisableIgnition() {
        return config.getBoolean("DisableIgnition");
    }

    public void setDisableIgnition(boolean disableIgnition) {
        config.set("DisableIgnition", disableIgnition);
        configFile.saveConfig();
    }

}
