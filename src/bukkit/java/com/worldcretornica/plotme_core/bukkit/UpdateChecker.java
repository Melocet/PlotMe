package com.worldcretornica.plotme_core.bukkit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Asks Modrinth for the newest PlotMe release (on enable, then every 6 hours) and tells the console
 * and plotme.admin players when this server runs an older one. Turned off with update-check: false.
 */
final class UpdateChecker implements Listener {

    private static final String PROJECT = "qhghrXgb";
    private static final String PAGE = "https://modrinth.com/plugin/plotme";
    private static final long EVERY_TICKS = 20L * 60 * 60 * 6;

    private final PlotMe_CorePlugin plugin;
    private final String current;
    private volatile String newer;

    UpdateChecker(PlotMe_CorePlugin plugin) {
        this.plugin = plugin;
        this.current = plugin.getDescription().getVersion();
    }

    void start() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, this::check, 20L * 10, EVERY_TICKS);
    }

    private void check() {
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(
                            "https://api.modrinth.com/v2/project/" + PROJECT + "/version?loaders=%5B%22paper%22%5D"))
                    .timeout(Duration.ofSeconds(15))
                    .header("User-Agent", "Melocet/PlotMe/" + current + " (update check)")
                    .GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return;
            String latest = latestRelease(JsonParser.parseString(response.body()).getAsJsonArray());
            if (latest == null || compare(latest, current) <= 0) return;
            if (!latest.equals(newer)) {
                plugin.getLogger().warning("A new PlotMe version is out: " + latest + " (this server runs " + current + "). " + PAGE);
            }
            newer = latest;
        } catch (Exception e) {
            // offline or Modrinth down: try again next time, no noise
        }
    }

    /** Modrinth lists the newest version first. */
    private static String latestRelease(JsonArray versions) {
        for (JsonElement el : versions) {
            JsonObject v = el.getAsJsonObject();
            if ("release".equals(v.get("version_type").getAsString())) return v.get("version_number").getAsString();
        }
        return null;
    }

    /** Compares dotted version numbers, ignoring a leading "v" and anything after a dash. */
    static int compare(String a, String b) {
        String[] x = clean(a).split("\\.");
        String[] y = clean(b).split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(part(x, i), part(y, i));
            if (d != 0) return d;
        }
        return 0;
    }

    private static String clean(String v) {
        v = v.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        int dash = v.indexOf('-');
        return dash >= 0 ? v.substring(0, dash) : v;
    }

    private static int part(String[] parts, int i) {
        if (i >= parts.length) return 0;
        try {
            return Integer.parseInt(parts[i].replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String latest = newer;
        Player p = event.getPlayer();
        if (latest == null || !p.hasPermission("plotme.admin")) return;
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) {
                p.sendMessage("§a[PlotMe] §fA new version is out: §e" + latest + " §7(you run " + current + ") §b" + PAGE);
            }
        }, 40L);
    }
}
