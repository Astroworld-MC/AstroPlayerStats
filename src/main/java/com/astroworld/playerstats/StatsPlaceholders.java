package com.astroworld.playerstats;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Map;

/**
 * PlaceholderAPI expansion for AstroPlayerStats.
 * Provides placeholders: %astrostats_playtime%, %astrostats_blocks_broken%,
 * %astrostats_blocks_placed%, %astrostats_mob_kills%, %astrostats_deaths%
 */
public class StatsPlaceholders extends PlaceholderExpansion {

    private final AstroPlayerStats plugin;

    public StatsPlaceholders(AstroPlayerStats plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "astrostats";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Astroworld";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        if (player == null) return "";

        Map<String, Object> data = plugin.getStats(player.getUniqueId());
        if (data == null) return "0";

        switch (params.toLowerCase()) {
            case "playtime":
                long seconds = (long) data.get("playtime_seconds");
                return (seconds / 3600) + "h " + ((seconds % 3600) / 60) + "m";
            case "playtime_hours":
                return String.valueOf(((long) data.get("playtime_seconds")) / 3600);
            case "playtime_raw":
                return String.valueOf(data.get("playtime_seconds"));
            case "blocks_broken":
                return String.valueOf(data.get("blocks_broken"));
            case "blocks_placed":
                return String.valueOf(data.get("blocks_placed"));
            case "mob_kills":
                return String.valueOf(data.get("mob_kills"));
            case "deaths":
                return String.valueOf(data.get("deaths"));
            default:
                return null;
        }
    }
}
