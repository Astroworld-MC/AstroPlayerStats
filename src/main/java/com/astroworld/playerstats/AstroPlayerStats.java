package com.astroworld.playerstats;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.*;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;

/**
 * AstroPlayerStats - Lightweight player statistics tracker.
 * Tracks playtime, blocks broken/placed, mob kills, and deaths.
 * Uses SQLite for persistent storage. Optional PlaceholderAPI support.
 *
 * @author Astroworld
 * @version 1.0.0
 * @see <a href="https://astroworldmc.com">Astroworld MC</a>
 */
public class AstroPlayerStats extends JavaPlugin implements Listener {

    private Connection database;
    private final Map<UUID, Long> joinTimes = new HashMap<>();
    private final Map<UUID, int[]> sessionStats = new HashMap<>();
    // Index: 0=blocks_broken, 1=blocks_placed, 2=mob_kills, 3=deaths

    @Override
    public void onEnable() {
        saveDefaultConfig();
        initDatabase();
        getServer().getPluginManager().registerEvents(this, this);

        // Track already online players (reload support)
        for (Player p : Bukkit.getOnlinePlayers()) {
            joinTimes.put(p.getUniqueId(), System.currentTimeMillis());
            sessionStats.put(p.getUniqueId(), new int[4]);
        }

        // Auto-save every 5 minutes
        long interval = getConfig().getLong("auto-save-interval", 6000L);
        Bukkit.getScheduler().runTaskTimerAsynchronously(this, this::saveAllStats, interval, interval);

        // PlaceholderAPI hook
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new StatsPlaceholders(this).register();
            getLogger().info("PlaceholderAPI expansion registered.");
        }

        getLogger().info("AstroPlayerStats enabled. Tracking player statistics.");
    }

    @Override
    public void onDisable() {
        saveAllStats();
        closeDatabase();
        getLogger().info("AstroPlayerStats disabled. Stats saved.");
    }

    // ---- Database ----

    private void initDatabase() {
        try {
            File dbFile = new File(getDataFolder(), "stats.db");
            getDataFolder().mkdirs();
            database = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());

            try (Statement stmt = database.createStatement()) {
                stmt.executeUpdate(
                    "CREATE TABLE IF NOT EXISTS player_stats (" +
                    "  uuid TEXT PRIMARY KEY," +
                    "  name TEXT NOT NULL," +
                    "  playtime_seconds INTEGER DEFAULT 0," +
                    "  blocks_broken INTEGER DEFAULT 0," +
                    "  blocks_placed INTEGER DEFAULT 0," +
                    "  mob_kills INTEGER DEFAULT 0," +
                    "  deaths INTEGER DEFAULT 0," +
                    "  first_join TEXT," +
                    "  last_seen TEXT" +
                    ")"
                );
            }
        } catch (SQLException e) {
            getLogger().log(Level.SEVERE, "Failed to initialize SQLite database", e);
        }
    }

    private void closeDatabase() {
        try {
            if (database != null && !database.isClosed()) {
                database.close();
            }
        } catch (SQLException e) {
            getLogger().log(Level.WARNING, "Error closing database", e);
        }
    }

    // ---- Stat tracking ----

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        joinTimes.put(uuid, System.currentTimeMillis());
        sessionStats.put(uuid, new int[4]);
        ensurePlayerRow(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        savePlayerStats(event.getPlayer());
        joinTimes.remove(uuid);
        sessionStats.remove(uuid);
    }

    @EventHandler
    public void onBlockBreak(BlockBreakEvent event) {
        if (!getConfig().getBoolean("track.blocks-broken", true)) return;
        int[] stats = sessionStats.get(event.getPlayer().getUniqueId());
        if (stats != null) stats[0]++;
    }

    @EventHandler
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!getConfig().getBoolean("track.blocks-placed", true)) return;
        int[] stats = sessionStats.get(event.getPlayer().getUniqueId());
        if (stats != null) stats[1]++;
    }

    @EventHandler
    public void onEntityDeath(EntityDeathEvent event) {
        if (!getConfig().getBoolean("track.mob-kills", true)) return;
        Player killer = event.getEntity().getKiller();
        if (killer != null) {
            int[] stats = sessionStats.get(killer.getUniqueId());
            if (stats != null) stats[2]++;
        }
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        if (!getConfig().getBoolean("track.deaths", true)) return;
        int[] stats = sessionStats.get(event.getEntity().getUniqueId());
        if (stats != null) stats[3]++;
    }

    // ---- Persistence ----

    private void ensurePlayerRow(Player player) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (PreparedStatement ps = database.prepareStatement(
                    "INSERT OR IGNORE INTO player_stats (uuid, name, first_join, last_seen) VALUES (?, ?, datetime('now'), datetime('now'))")) {
                ps.setString(1, player.getUniqueId().toString());
                ps.setString(2, player.getName());
                ps.executeUpdate();
            } catch (SQLException e) {
                getLogger().log(Level.WARNING, "Error ensuring player row for " + player.getName(), e);
            }
        });
    }

    private void savePlayerStats(Player player) {
        UUID uuid = player.getUniqueId();
        Long joinTime = joinTimes.get(uuid);
        int[] stats = sessionStats.get(uuid);
        if (joinTime == null || stats == null) return;

        long sessionSeconds = (System.currentTimeMillis() - joinTime) / 1000;
        int broken = stats[0];
        int placed = stats[1];
        int kills = stats[2];
        int deaths = stats[3];

        // Reset session
        joinTimes.put(uuid, System.currentTimeMillis());
        sessionStats.put(uuid, new int[4]);

        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try (PreparedStatement ps = database.prepareStatement(
                    "UPDATE player_stats SET " +
                    "name = ?, " +
                    "playtime_seconds = playtime_seconds + ?, " +
                    "blocks_broken = blocks_broken + ?, " +
                    "blocks_placed = blocks_placed + ?, " +
                    "mob_kills = mob_kills + ?, " +
                    "deaths = deaths + ?, " +
                    "last_seen = datetime('now') " +
                    "WHERE uuid = ?")) {
                ps.setString(1, player.getName());
                ps.setLong(2, sessionSeconds);
                ps.setInt(3, broken);
                ps.setInt(4, placed);
                ps.setInt(5, kills);
                ps.setInt(6, deaths);
                ps.setString(7, uuid.toString());
                ps.executeUpdate();
            } catch (SQLException e) {
                getLogger().log(Level.WARNING, "Error saving stats for " + player.getName(), e);
            }
        });
    }

    private void saveAllStats() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            savePlayerStats(p);
        }
    }

    // ---- Query ----

    /**
     * Get stats for a player by UUID. Returns null if not found.
     */
    public Map<String, Object> getStats(UUID uuid) {
        try (PreparedStatement ps = database.prepareStatement(
                "SELECT * FROM player_stats WHERE uuid = ?")) {
            ps.setString(1, uuid.toString());
            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                Map<String, Object> data = new HashMap<>();
                data.put("name", rs.getString("name"));
                data.put("playtime_seconds", rs.getLong("playtime_seconds"));
                data.put("blocks_broken", rs.getInt("blocks_broken"));
                data.put("blocks_placed", rs.getInt("blocks_placed"));
                data.put("mob_kills", rs.getInt("mob_kills"));
                data.put("deaths", rs.getInt("deaths"));
                data.put("first_join", rs.getString("first_join"));
                data.put("last_seen", rs.getString("last_seen"));
                return data;
            }
        } catch (SQLException e) {
            getLogger().log(Level.WARNING, "Error querying stats", e);
        }
        return null;
    }

    // ---- Commands ----

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("stats")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                if (!sender.hasPermission("astrostats.reload")) {
                    sender.sendMessage("§cYou don't have permission to reload stats.");
                    return true;
                }
                reloadConfig();
                sender.sendMessage("§aAstroPlayerStats config reloaded.");
                return true;
            }

            Player target;
            if (args.length > 0) {
                target = Bukkit.getPlayerExact(args[0]);
                if (target == null) {
                    // Try offline lookup
                    UUID offlineUuid = null;
                    try (PreparedStatement ps = database.prepareStatement(
                            "SELECT uuid FROM player_stats WHERE LOWER(name) = LOWER(?)")) {
                        ps.setString(1, args[0]);
                        ResultSet rs = ps.executeQuery();
                        if (rs.next()) {
                            offlineUuid = UUID.fromString(rs.getString("uuid"));
                        }
                    } catch (SQLException ignored) {}

                    if (offlineUuid != null) {
                        Map<String, Object> data = getStats(offlineUuid);
                        if (data != null) {
                            sendStatsMessage(sender, (String) data.get("name"), data);
                            return true;
                        }
                    }
                    sender.sendMessage("§cPlayer not found: " + args[0]);
                    return true;
                }
            } else {
                if (!(sender instanceof Player)) {
                    sender.sendMessage("§cUsage: /stats <player>");
                    return true;
                }
                target = (Player) sender;
            }

            // Save current session first for accurate data
            savePlayerStats(target);

            Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
                Map<String, Object> data = getStats(target.getUniqueId());
                if (data == null) {
                    sender.sendMessage("§cNo stats found for " + target.getName());
                    return;
                }
                Bukkit.getScheduler().runTask(this, () -> sendStatsMessage(sender, target.getName(), data));
            });
            return true;
        }
        return false;
    }

    private void sendStatsMessage(CommandSender sender, String name, Map<String, Object> data) {
        long seconds = (long) data.get("playtime_seconds");
        long hours = seconds / 3600;
        long mins = (seconds % 3600) / 60;

        String prefix = getConfig().getString("messages.prefix", "§6§lStats");
        sender.sendMessage("");
        sender.sendMessage(prefix + " §f" + name);
        sender.sendMessage("§7Playtime: §f" + hours + "h " + mins + "m");
        sender.sendMessage("§7Blocks Broken: §f" + data.get("blocks_broken"));
        sender.sendMessage("§7Blocks Placed: §f" + data.get("blocks_placed"));
        sender.sendMessage("§7Mob Kills: §f" + data.get("mob_kills"));
        sender.sendMessage("§7Deaths: §f" + data.get("deaths"));
        sender.sendMessage("");
    }
}
