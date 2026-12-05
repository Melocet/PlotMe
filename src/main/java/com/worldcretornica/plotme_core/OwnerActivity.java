package com.worldcretornica.plotme_core;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.concurrent.TimeUnit;

/**
 * When a plot's owner was last on this server. Paper already records every player's last
 * login and logout, so nothing extra is stored: an owner who never played here (a plot given
 * with /plotme claim &lt;name&gt;) counts from the day the plot was created.
 */
public final class OwnerActivity {

    private OwnerActivity() {
    }

    /** Whole days since the owner was last here; 0 while they are online or were here today. */
    public static long daysAway(Plot plot) {
        OfflinePlayer owner = Bukkit.getOfflinePlayer(plot.getOwnerId());
        if (owner.isOnline()) {
            return 0;
        }
        long seen = owner.getLastSeen();
        if (seen > 0) {
            return Math.max(0, TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - seen));
        }
        try {
            LocalDate created = LocalDate.parse(plot.getCreatedDate());
            return Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(created, LocalDate.now()));
        } catch (DateTimeParseException | NullPointerException e) {
            return 0;
        }
    }

    /** "online now", "today", "1 day ago", "23 days ago". */
    public static String describe(Plot plot) {
        if (Bukkit.getOfflinePlayer(plot.getOwnerId()).isOnline()) {
            return "online now";
        }
        long days = daysAway(plot);
        return days == 0 ? "today" : days == 1 ? "1 day ago" : days + " days ago";
    }
}
