package fr.nexora.pillargame.game;

import fr.nexora.network.common.game.GameState;
import fr.nexora.network.common.lifecycle.GameLifecycleState;
import fr.nexora.network.common.api.MiniGameRuntimeAPI;
import fr.nexora.network.common.api.StatsController;
import fr.nexora.network.paper.Main;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

public final class PillarGameManager {


    private static final class CombatTag {
        private final UUID attackerId;
        private final long timestamp;

        private CombatTag(UUID attackerId, long timestamp) {
            this.attackerId = attackerId;
            this.timestamp = timestamp;
        }
    }

    private enum Phase {
        WAITING,
        STARTING,
        FROZEN,
        INGAME,
        ENDING
    }

    private final JavaPlugin plugin;
    private final Main core;
    private final MiniGameRuntimeAPI runtime;
    private final FileConfiguration suddenDeathConfig;

    private final Set<UUID> alive = new HashSet<>();
    private final Set<UUID> participants = new HashSet<>();
    private final Map<UUID, Location> pillarLocations = new HashMap<>();
    private final List<Material> itemPool = new ArrayList<>();
    private final List<Material> suddenDeathPool = new ArrayList<>();
    private final Set<Location> generatedPillars = new HashSet<>();
    private final Set<Location> placedBlocks = new HashSet<>();
    private final Map<UUID, Integer> kills = new HashMap<>();
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final Map<UUID, CombatTag> lastAttackers = new HashMap<>();
    private final Set<UUID> initializedPlayers = new HashSet<>();

    private BossBar bossBar;
    private BukkitTask lobbyTask;
    private BukkitTask countdownTask;
    private BukkitTask itemTask;
    private BukkitTask restartTask;
    private BukkitTask suddenDeathTask;
    private BukkitTask suddenDeathEndTask;
    private BukkitTask waitingActionbarTask;
    private BukkitTask scoreboardTask;

    private Phase phase = Phase.WAITING;
    private boolean frozen = false;
    private boolean suddenDeath = false;
    private boolean forcedCountdown = false;
    private int countdownSecondsLeft = -1;
    private long gameStartMillis = 0L;
    private long suddenDeathStartMillis = 0L;
    private long frozenRemainingSeconds = -1L;
    private String finalWinnerName = null;
    private boolean noWinner = false;

    public PillarGameManager(JavaPlugin plugin, Main core, FileConfiguration suddenDeathConfig) {
        this.plugin = plugin;
        this.core = core;
        this.runtime = core;
        this.suddenDeathConfig = suddenDeathConfig;
        rebuildItemPool();
        rebuildSuddenDeathPool();
    }

    public boolean isAlive(Player player) {
        return alive.contains(player.getUniqueId());
    }

    public boolean isInActiveGame() {
        return phase == Phase.STARTING || phase == Phase.FROZEN || phase == Phase.INGAME;
    }

    public boolean isFrozen() {
        return frozen;
    }

    public boolean canTakeDamage() {
        return phase == Phase.INGAME;
    }

    public boolean canPvp() {
        return phase == Phase.INGAME && !frozen;
    }

    public boolean isBuildTracked() {
        return phase == Phase.INGAME || phase == Phase.FROZEN;
    }

    public void trackPlacedBlock(Block block) {
        if (block != null) {
            placedBlocks.add(block.getLocation());
        }
    }

    public void startLobbyLoop() {
        stopTask(lobbyTask);
        stopTask(waitingActionbarTask);
        stopTask(scoreboardTask);
        lobbyTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickLobby, 20L, 20L);
        waitingActionbarTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickWaitingActionBar, 0L, 20L);
        scoreboardTask = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAllScoreboards, 0L, 20L);
        markWaiting();
    }

    public void markWaiting() {
        phase = Phase.WAITING;
        frozen = false;
        suddenDeath = false;
        frozenRemainingSeconds = -1L;
        finalWinnerName = null;
        noWinner = false;
        clearBossBar();
        sync(GameLifecycleState.WAITING, true, GameState.WAITING);
        updateAllScoreboards();
    }

    private void tickWaitingActionBar() {
        if (phase != Phase.WAITING && phase != Phase.STARTING) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            ensurePlayerReady(player);
        }

        int current = Bukkit.getOnlinePlayers().size();
        int max = plugin.getConfig().getInt("max-players", 8);
        String raw = plugin.getConfig().getString("messages.waiting-actionbar");
        if (raw == null || raw.isBlank()) {
            raw = "&8[&cPillar&8] &fEn attente du début de la partie &7• &f%current%&8/&f%max%";
        }
        String msg = color(raw.replace("%current%", String.valueOf(current)).replace("%max%", String.valueOf(max)));
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendActionBar(Component.text(msg));
        }
    }

    private void tickLobby() {
        if (phase == Phase.ENDING || phase == Phase.FROZEN || phase == Phase.INGAME) {
            return;
        }

        int currentPlayers = Bukkit.getOnlinePlayers().size();
        int minPlayers = plugin.getConfig().getInt("min-players", 2);

        if (currentPlayers >= minPlayers) {
            if (phase != Phase.STARTING) {
                beginCountdown();
            }
        } else {
            if (phase == Phase.STARTING && !forcedCountdown) {
                cancelCountdown(color(message("not-enough")));
            } else {
                sync(GameLifecycleState.WAITING, true, GameState.WAITING);
            }
        }
    }

    public void forceStart() {
        if (phase == Phase.INGAME || phase == Phase.FROZEN || phase == Phase.ENDING) {
            return;
        }
        beginCountdown(true);
        countdownSecondsLeft = 1;
    }

    private void beginCountdown() {
        beginCountdown(false);
    }

    private void beginCountdown(boolean forced) {
        stopTask(countdownTask);
        phase = Phase.STARTING;
        forcedCountdown = forced;
        countdownSecondsLeft = plugin.getConfig().getInt("countdown-seconds", 10);
        sync(GameLifecycleState.STARTING, true, GameState.STARTING);

        countdownTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            List<Player> players = limitedPlayers();
            int minPlayers = plugin.getConfig().getInt("min-players", 2);

            if (players.isEmpty() || (!forcedCountdown && players.size() < minPlayers)) {
                cancelCountdown(color(message("not-enough")));
                return;
            }

            if (countdownSecondsLeft <= 0) {
                stopTask(countdownTask);
                forcedCountdown = false;
                startGame(players);
                return;
            }

            broadcast(color(message("countdown").replace("%seconds%", String.valueOf(countdownSecondsLeft))));
            countdownSecondsLeft--;
        }, 0L, 20L);
    }

    private void cancelCountdown(String reason) {
        stopTask(countdownTask);
        phase = Phase.WAITING;
        forcedCountdown = false;
        if (reason != null && !reason.isBlank()) {
            broadcast(reason);
        }
        sync(GameLifecycleState.WAITING, true, GameState.WAITING);
    }

    private void startGame(List<Player> startingPlayers) {
        World world = gameWorld();
        if (world == null) {
            plugin.getLogger().warning("Configured world not found.");
            cancelCountdown(null);
            return;
        }

        phase = Phase.FROZEN;
        frozen = true;
        suddenDeath = false;
        noWinner = false;
        finalWinnerName = null;
        gameStartMillis = System.currentTimeMillis();
        suddenDeathStartMillis = 0L;
        frozenRemainingSeconds = plugin.getConfig().getInt("max-game-seconds", 300);
        alive.clear();
        participants.clear();
        pillarLocations.clear();
        generatedPillars.clear();
        placedBlocks.clear();
        kills.clear();
        lastAttackers.clear();
        clearBossBar();
        stopTask(suddenDeathTask);
        stopTask(suddenDeathEndTask);

        for (Player player : startingPlayers) {
            initializedPlayers.add(player.getUniqueId());
            resetPlayer(player);
            player.setGameMode(GameMode.SURVIVAL);
            participants.add(player.getUniqueId());
            alive.add(player.getUniqueId());
            kills.put(player.getUniqueId(), 0);
            recordGamePlayed(player.getUniqueId());
        }

        buildAndAssignPillars(world, startingPlayers);
        sync(GameLifecycleState.STARTING, false, GameState.STARTING);
        updateAllScoreboards();

        int freezeSeconds = plugin.getConfig().getInt("freeze-seconds", 2);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (phase == Phase.ENDING) {
                return;
            }
            frozen = false;
            phase = Phase.INGAME;
            broadcast(color(message("start")));
            sync(GameLifecycleState.INGAME, false, GameState.INGAME);
            startItemLoop();
            startSuddenDeathTimer();
        }, Math.max(1, freezeSeconds) * 20L);
    }

    private void startSuddenDeathTimer() {
        stopTask(suddenDeathTask);
        stopTask(suddenDeathEndTask);

        int maxGameSeconds = Math.max(1, plugin.getConfig().getInt("max-game-seconds", 300));
        suddenDeathTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (phase != Phase.INGAME || suddenDeath) {
                return;
            }
            suddenDeath = true;
            suddenDeathStartMillis = System.currentTimeMillis();
            broadcast(color(message("sudden-death")));
            String title = color(message("sudden-death"));
            String subtitle = color(message("sudden-death-subtitle"));
            for (Player player : Bukkit.getOnlinePlayers()) {
                player.sendTitle(title, subtitle, 10, 50, 20);
            }

            int suddenDeathSeconds = Math.max(1, plugin.getConfig().getInt("sudden-death-seconds", 60));
            suddenDeathEndTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (phase == Phase.INGAME && alive.size() > 1) {
                    finishGameNoWinner();
                }
            }, suddenDeathSeconds * 20L);
        }, maxGameSeconds * 20L);
    }

    private void buildAndAssignPillars(World world, List<Player> players) {
        double centerX = plugin.getConfig().getDouble("center.x", 0.5D);
        double centerY = plugin.getConfig().getDouble("center.y", 120.0D);
        double centerZ = plugin.getConfig().getDouble("center.z", 0.5D);
        double spacing = plugin.getConfig().getDouble("pillar.spacing", 8.0D);
        int height = Math.max(1, plugin.getConfig().getInt("pillar.height", 18));
        int topYOffset = plugin.getConfig().getInt("pillar.top-y-offset", 0);
        int count = players.size();

        double radius;
        if (count <= 1) {
            radius = 0.0D;
        } else if (count == 2) {
            radius = spacing / 2.0D;
        } else {
            radius = spacing / (2.0D * Math.sin(Math.PI / count));
        }

        for (int i = 0; i < count; i++) {
            Player player = players.get(i);

            double angle = (Math.PI * 2D * i) / count - (Math.PI / 2D);
            double x = centerX + Math.cos(angle) * radius;
            double z = centerZ + Math.sin(angle) * radius;
            int blockX = (int) Math.round(x);
            int blockZ = (int) Math.round(z);
            int topY = (int) Math.floor(centerY) + topYOffset;

            for (int y = topY - height + 1; y <= topY; y++) {
                Location blockLoc = new Location(world, blockX, y, blockZ);
                world.getBlockAt(blockLoc).setType(Material.BEDROCK, false);
                generatedPillars.add(blockLoc);
            }

            Location stand = new Location(world, blockX + 0.5D, topY + 1.0D, blockZ + 0.5D, (float) Math.toDegrees(angle + Math.PI), 0.0F);
            pillarLocations.put(player.getUniqueId(), stand.clone());
            player.teleport(stand, PlayerTeleportEvent.TeleportCause.PLUGIN);
            player.setGameMode(GameMode.SURVIVAL);
        }
    }

    private void startItemLoop() {
        stopTask(itemTask);
        clearBossBar();

        int interval = Math.max(1, plugin.getConfig().getInt("item-interval-seconds", 3));
        bossBar = Bukkit.createBossBar(color("&bProchain item dans &f" + interval + "s"), BarColor.BLUE, BarStyle.SEGMENTED_10);
        refreshBossBarAlivePlayers();

        final int[] timeLeft = {interval};
        itemTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (phase != Phase.INGAME) {
                stopTask(itemTask);
                return;
            }

            if (alive.size() <= 1) {
                finishGameWithWinner();
                return;
            }

            if (timeLeft[0] <= 0) {
                giveDifferentItemsToAlivePlayers();
                timeLeft[0] = interval;
            }

            bossBar.setProgress(Math.max(0.0D, Math.min(1.0D, timeLeft[0] / (double) interval)));
            String title = suddenDeath
                    ? "&cMort subite &8| &bProchain item dans &f" + timeLeft[0] + "s"
                    : "&bProchain item dans &f" + timeLeft[0] + "s";
            bossBar.setTitle(color(title));
            refreshBossBarAlivePlayers();
            timeLeft[0]--;
        }, 0L, 20L);
    }

    private void giveDifferentItemsToAlivePlayers() {
        List<Player> players = alivePlayers();
        if (players.isEmpty()) {
            return;
        }

        List<Material> source = pickPoolForThisGive();
        if (source.isEmpty()) {
            return;
        }

        List<Material> shuffled = new ArrayList<>(source);
        Collections.shuffle(shuffled);

        for (int i = 0; i < players.size(); i++) {
            Material material = shuffled.get(i % shuffled.size());
            players.get(i).getInventory().addItem(new ItemStack(material, 1));
        }
    }

    private List<Material> pickPoolForThisGive() {
        if (suddenDeath && !suddenDeathPool.isEmpty()) {
            int roll = ThreadLocalRandom.current().nextInt(3);
            if (roll != 0) {
                return suddenDeathPool;
            }
        }
        return itemPool;
    }

    private void refreshBossBarAlivePlayers() {
        if (bossBar == null) {
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isAlive(player)) {
                if (!bossBar.getPlayers().contains(player)) {
                    bossBar.addPlayer(player);
                }
            } else {
                bossBar.removePlayer(player);
            }
        }
    }

    public void handleMove(Player player, Location to) {
        if (!isInActiveGame() || to == null) {
            return;
        }

        if (frozen && isAlive(player)) {
            Location from = player.getLocation();
            if (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ()) {
                to.setX(from.getX());
                to.setY(from.getY());
                to.setZ(from.getZ());
            }
        }

        double eliminationY = plugin.getConfig().getDouble("elimination-y", 95.0D);
        if (phase == Phase.INGAME && isAlive(player) && to.getY() <= eliminationY) {
            eliminate(player, null);
        }
    }

    public void registerAttack(Player victim, Player attacker) {
        if (victim == null || attacker == null) {
            return;
        }
        if (!isInActiveGame() || !isAlive(victim) || !isAlive(attacker)) {
            return;
        }
        if (victim.getUniqueId().equals(attacker.getUniqueId())) {
            return;
        }
        lastAttackers.put(victim.getUniqueId(), new CombatTag(attacker.getUniqueId(), System.currentTimeMillis()));
    }

    public void handleQuit(Player player) {
        boolean wasAlive = alive.remove(player.getUniqueId());
        participants.remove(player.getUniqueId());
        initializedPlayers.remove(player.getUniqueId());

        if (phase == Phase.STARTING && !forcedCountdown) {
            int minPlayers = plugin.getConfig().getInt("min-players", 2);
            if (limitedPlayers().size() < minPlayers) {
                cancelCountdown(color(message("not-enough")));
            }
        } else if (phase == Phase.INGAME || phase == Phase.FROZEN) {
            if (wasAlive) {
                recordLoss(player.getUniqueId());
                recordDeath(player.getUniqueId());
            }
            checkForFinish();
        }

        sync(currentLifecycleState(), phase == Phase.WAITING, currentGameState());
        updateAllScoreboards();
    }

    private void ensurePlayerReady(Player player) {
        if (!initializedPlayers.add(player.getUniqueId())) {
            return;
        }
        resetPlayer(player);
        player.setGameMode(GameMode.SURVIVAL);
        player.teleport(generalSpawn(), PlayerTeleportEvent.TeleportCause.PLUGIN);
        updateScoreboard(player);
        sync(currentLifecycleState(), phase == Phase.WAITING, currentGameState());
    }

    public void handleDeath(Player player, Player killer) {
        if (phase == Phase.INGAME && isAlive(player)) {
            eliminate(player, killer);
        }
    }

    public void eliminate(Player player, Player killer) {
        UUID uuid = player.getUniqueId();
        if (!alive.remove(uuid)) {
            return;
        }

        Player resolvedKiller = resolveKiller(player, killer);

        recordLoss(uuid);
        recordDeath(uuid);

        if (resolvedKiller != null && !resolvedKiller.getUniqueId().equals(uuid)) {
            kills.merge(resolvedKiller.getUniqueId(), 1, Integer::sum);
            recordKill(resolvedKiller.getUniqueId());
        }

        lastAttackers.remove(uuid);

        player.sendMessage(prefix() + color(message("eliminated")));
        player.setGameMode(GameMode.SPECTATOR);

        Location spectate = pillarLocations.get(uuid);
        if (spectate != null) {
            player.teleport(spectate, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }

        updateAllScoreboards();
        checkForFinish();
    }

    private Player resolveKiller(Player victim, Player directKiller) {
        if (directKiller != null && !directKiller.getUniqueId().equals(victim.getUniqueId())) {
            return directKiller;
        }

        CombatTag tag = lastAttackers.get(victim.getUniqueId());
        if (tag == null) {
            return null;
        }

        int assistWindowSeconds = Math.max(1, plugin.getConfig().getInt("kill-credit-window-seconds", 15));
        long maxAgeMillis = assistWindowSeconds * 1000L;
        if (System.currentTimeMillis() - tag.timestamp > maxAgeMillis) {
            lastAttackers.remove(victim.getUniqueId());
            return null;
        }

        Player attacker = Bukkit.getPlayer(tag.attackerId);
        if (attacker == null || !attacker.isOnline() || !isAlive(attacker)) {
            lastAttackers.remove(victim.getUniqueId());
            return null;
        }

        return attacker;
    }

    private void checkForFinish() {
        if ((phase == Phase.INGAME || phase == Phase.FROZEN) && alive.size() <= 1) {
            finishGameWithWinner();
        }
    }

    private void finishGameWithWinner() {
        if (phase == Phase.ENDING) {
            return;
        }

        phase = Phase.ENDING;
        frozen = false;
        stopActiveTasks();
        clearBossBar();

        Player winner = alivePlayers().stream().findFirst().orElse(null);
        if (winner != null) {
            finalWinnerName = winner.getName();
            noWinner = false;
            recordWin(winner.getUniqueId());
            winner.setGameMode(GameMode.ADVENTURE);
            broadcast(color(message("winner").replace("%player%", winner.getName())));
        }

        freezeCurrentRemainingTime();
        cleanupArena();
        updateAllScoreboards();
        finishAndRestart(winner, false);
    }

    private void finishGameNoWinner() {
        if (phase == Phase.ENDING) {
            return;
        }

        phase = Phase.ENDING;
        frozen = false;
        stopActiveTasks();
        clearBossBar();

        noWinner = true;
        finalWinnerName = null;
        freezeCurrentRemainingTime();
        broadcast(color(message("no-winner")));
        cleanupArena();
        updateAllScoreboards();
        finishAndRestart(null, true);
    }

    private void finishAndRestart(Player winner, boolean noWinnerFlag) {
        Location spawn = generalSpawn();
        for (Player player : Bukkit.getOnlinePlayers()) {
            resetPlayer(player);
            player.setGameMode(GameMode.SURVIVAL);
            player.teleport(spawn, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }

        sync(GameLifecycleState.ENDING, false, GameState.ENDING);

        int restartDelay = Math.max(1, plugin.getConfig().getInt("restart-delay-seconds", 10));
        restartTask = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            String reason = color(message("kick-reason"));
            for (Player player : Bukkit.getOnlinePlayers()) {
                player.kickPlayer(reason);
            }

            Bukkit.getScheduler().runTaskLater(plugin, () ->
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "restart"), 10L);
        }, restartDelay * 20L);
    }

    private void freezeCurrentRemainingTime() {
        frozenRemainingSeconds = computeRemainingSeconds();
    }

    private long computeRemainingSeconds() {
        long remain;
        if (phase == Phase.WAITING) {
            remain = plugin.getConfig().getInt("max-game-seconds", 300);
        } else if (suddenDeath) {
            long sudden = Math.max(1, plugin.getConfig().getInt("sudden-death-seconds", 60));
            long elapsed = suddenDeathStartMillis <= 0L ? 0L : (System.currentTimeMillis() - suddenDeathStartMillis) / 1000L;
            remain = Math.max(0L, sudden - elapsed);
        } else {
            long total = Math.max(1, plugin.getConfig().getInt("max-game-seconds", 300));
            long elapsed = gameStartMillis <= 0L ? 0L : (System.currentTimeMillis() - gameStartMillis) / 1000L;
            remain = Math.max(0L, total - elapsed);
        }
        return remain;
    }

    private void cleanupArena() {
        World world = gameWorld();
        if (world == null) {
            return;
        }

        for (Location loc : new java.util.HashSet<>(placedBlocks)) {
            world.getBlockAt(loc).setType(Material.AIR, false);
            for (org.bukkit.block.BlockFace face : org.bukkit.block.BlockFace.values()) {
                if (face == org.bukkit.block.BlockFace.SELF) continue;
                Block nearby = world.getBlockAt(loc).getRelative(face);
                Material type = nearby.getType();
                if (type == Material.WATER || type == Material.LAVA || type == Material.COBWEB || type == Material.FIRE || type == Material.SOUL_FIRE) {
                    nearby.setType(Material.AIR, false);
                }
            }
        }
        placedBlocks.clear();

        for (Location loc : generatedPillars) {
            world.getBlockAt(loc).setType(Material.AIR, false);
        }
        generatedPillars.clear();

        double centerX = plugin.getConfig().getDouble("center.x", 0.5D);
        double centerY = plugin.getConfig().getDouble("center.y", 120.0D);
        double centerZ = plugin.getConfig().getDouble("center.z", 0.5D);
        double spacing = plugin.getConfig().getDouble("pillar.spacing", 8.0D);
        int maxPlayers = plugin.getConfig().getInt("max-players", 8);
        int height = Math.max(1, plugin.getConfig().getInt("pillar.height", 18));
        int extraRadius = plugin.getConfig().getInt("arena-cleanup.extra-radius", 20);
        int minYOffset = plugin.getConfig().getInt("arena-cleanup.min-y-offset", 30);
        int maxYOffset = plugin.getConfig().getInt("arena-cleanup.max-y-offset", 20);

        double maxRadius = maxPlayers <= 2 ? spacing / 2.0D : spacing / (2.0D * Math.sin(Math.PI / maxPlayers));
        double cleanupRadius = maxRadius + extraRadius;

        for (Entity entity : world.getNearbyEntities(new Location(world, centerX, centerY, centerZ), cleanupRadius, height + minYOffset + maxYOffset, cleanupRadius)) {
            if (entity instanceof Player) {
                continue;
            }
            if (entity instanceof LivingEntity living) {
                living.setHealth(0.0D);
            } else {
                entity.remove();
            }
        }
    }

    public void shutdown() {
        stopTask(lobbyTask);
        stopTask(waitingActionbarTask);
        stopTask(scoreboardTask);
        stopActiveTasks();
        clearBossBar();
    }

    private void stopActiveTasks() {
        stopTask(countdownTask);
        stopTask(itemTask);
        stopTask(restartTask);
        stopTask(suddenDeathTask);
        stopTask(suddenDeathEndTask);
    }

    private void sync(GameLifecycleState lifecycleState, boolean joinable, GameState state) {
        core.lifecycle().setState(lifecycleState);
        core.lifecycle().setJoinable(joinable);
        core.updateState(core.getServerName(), state);
        core.setJoinable(core.getServerName(), joinable);
        core.updatePlayers(core.getServerName(), Bukkit.getOnlinePlayers().size(), plugin.getConfig().getInt("max-players", 8));
    }

    private GameLifecycleState currentLifecycleState() {
        return switch (phase) {
            case WAITING -> GameLifecycleState.WAITING;
            case STARTING, FROZEN -> GameLifecycleState.STARTING;
            case INGAME -> GameLifecycleState.INGAME;
            case ENDING -> GameLifecycleState.ENDING;
        };
    }

    private GameState currentGameState() {
        return switch (phase) {
            case WAITING -> GameState.WAITING;
            case STARTING, FROZEN -> GameState.STARTING;
            case INGAME -> GameState.INGAME;
            case ENDING -> GameState.ENDING;
        };
    }

    private void rebuildItemPool() {
        itemPool.clear();
        Set<String> blacklist = plugin.getConfig().getStringList("item-blacklist").stream()
                .map(String::trim)
                .map(String::toUpperCase)
                .collect(Collectors.toSet());

        for (Material material : Material.values()) {
            if (material.isItem() && !blacklist.contains(material.name())) {
                itemPool.add(material);
            }
        }
    }

    private void rebuildSuddenDeathPool() {
        suddenDeathPool.clear();
        for (String raw : suddenDeathConfig.getStringList("items")) {
            try {
                Material material = Material.valueOf(raw.trim().toUpperCase(Locale.ROOT));
                if (material.isItem()) {
                    suddenDeathPool.add(material);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private List<Player> limitedPlayers() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        int maxPlayers = plugin.getConfig().getInt("max-players", 8);
        if (players.size() > maxPlayers) {
            return new ArrayList<>(players.subList(0, maxPlayers));
        }
        return players;
    }

    private List<Player> alivePlayers() {
        return Bukkit.getOnlinePlayers().stream()
                .filter(this::isAlive)
                .collect(Collectors.toList());
    }

    private World gameWorld() {
        return Bukkit.getWorld(plugin.getConfig().getString("world", "world"));
    }

    private Location generalSpawn() {
        World world = gameWorld();
        return new Location(
                world,
                plugin.getConfig().getDouble("general-spawn.x", 0.5D),
                plugin.getConfig().getDouble("general-spawn.y", 100.0D),
                plugin.getConfig().getDouble("general-spawn.z", 0.5D),
                (float) plugin.getConfig().getDouble("general-spawn.yaw", 0.0D),
                (float) plugin.getConfig().getDouble("general-spawn.pitch", 0.0D)
        );
    }

    private void resetPlayer(Player player) {
        player.getInventory().clear();
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
        if (player.getAttribute(Attribute.GENERIC_MAX_HEALTH) != null) {
            player.setHealth(player.getAttribute(Attribute.GENERIC_MAX_HEALTH).getValue());
        } else {
            player.setHealth(20.0D);
        }
        player.setFoodLevel(20);
        player.setFallDistance(0F);
        player.setFireTicks(0);
        player.setVelocity(new Vector());
    }

    private void updateAllScoreboards() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            updateScoreboard(player);
        }
    }

    private void updateScoreboard(Player player) {
        Scoreboard board = boards.computeIfAbsent(player.getUniqueId(), uuid -> Bukkit.getScoreboardManager().getNewScoreboard());

        Objective objective = board.getObjective("pillar");
        String topTitle = getCurrentScoreboardTitle();

        if (objective == null) {
            objective = board.registerNewObjective("pillar", "dummy", Component.text(color(topTitle)));
            objective.setDisplaySlot(DisplaySlot.SIDEBAR);
        } else {
            objective.displayName(Component.text(color(topTitle)));
        }

        for (Team team : board.getTeams()) {
            team.unregister();
        }
        for (String entry : new ArrayList<>(board.getEntries())) {
            board.resetScores(entry);
        }

        String primary = noWinner ? "§c" : (suddenDeath ? "§c" : "§6");
        String secondary = noWinner ? "§4" : (suddenDeath ? "§4" : "§8");
        String value = "§f";
        String stateLine = switch (phase) {
            case WAITING -> "§7En attente";
            case STARTING, FROZEN -> "§eDémarrage";
            case INGAME -> suddenDeath ? "§cMort subite" : "§aEn jeu";
            case ENDING -> finalWinnerName != null ? "§6Victoire" : "§cTerminé";
        };

        setLine(board, objective, 11, "l1", secondary + "§m----------------");
        if (phase == Phase.ENDING && finalWinnerName != null) {
            setLine(board, objective, 10, "l2", "§fGagnant: §6" + finalWinnerName);
        } else if (phase == Phase.ENDING && noWinner) {
            setLine(board, objective, 10, "l2", "§fRésultat: §cAucun");
        } else {
            setLine(board, objective, 10, "l2", "§fMode: §6Pillar");
        }
        setLine(board, objective, 9, "l3", "§fStatut: " + stateLine);
        setLine(board, objective, 8, "l4", "§fJoueurs: " + value + alive.size() + "/" + plugin.getConfig().getInt("max-players", 8));
        setLine(board, objective, 7, "l5", "§fTemps: " + value + formatRemainingTime());
        setLine(board, objective, 6, "l6", "§fKills: " + value + kills.getOrDefault(player.getUniqueId(), 0));
        if (phase == Phase.ENDING && finalWinnerName != null) {
            setLine(board, objective, 5, "l7", "§eFin de partie");
        } else if (phase == Phase.ENDING && noWinner) {
            setLine(board, objective, 5, "l7", "§cMatch nul");
        } else {
            setLine(board, objective, 5, "l7", suddenDeath ? "§c⚠ Phase finale" : "§8");
        }
        setLine(board, objective, 4, "l8", "§7" + player.getName());
        setLine(board, objective, 3, "l9", "§8play.oricube.fr");
        setLine(board, objective, 2, "l10", secondary + "§m----------------");

        player.setScoreboard(board);
    }

    private String getCurrentScoreboardTitle() {
        if (phase == Phase.ENDING && finalWinnerName != null) {
            return plugin.getConfig().getString("scoreboard.winner-title", "&6&lGagnant") + " &f" + finalWinnerName;
        }
        if (phase == Phase.ENDING && noWinner) {
            return plugin.getConfig().getString("scoreboard.no-winner-title", "&c&lAucun gagnant");
        }
        if (suddenDeath) {
            return plugin.getConfig().getString("scoreboard.sudden-death-title", "&c&lMORT SUBITE");
        }
        return plugin.getConfig().getString("scoreboard.title", "&6&lORI&f&lCUBE");
    }

    private void setLine(Scoreboard board, Objective objective, int score, String teamName, String text) {
        Team team = board.registerNewTeam(teamName + score);
        String entry = "§" + Integer.toHexString(Math.max(0, Math.min(15, score)));
        team.addEntry(entry);
        team.prefix(Component.text(color(text)));
        objective.getScore(entry).setScore(score);
    }

    private String formatRemainingTime() {
        long remain = (phase == Phase.ENDING && frozenRemainingSeconds >= 0L)
                ? frozenRemainingSeconds
                : computeRemainingSeconds();

        long minutes = remain / 60L;
        long seconds = remain % 60L;
        return String.format("%02d:%02d", minutes, seconds);
    }

    private String modeId() {
        return plugin.getConfig().getString("mode-id", "oricubepillar");
    }

    private StatsController statsController() {
        return runtime.stats();
    }

    private void recordGamePlayed(UUID playerId) {
        recordStat("game", playerId, () -> statsController().addGamePlayed(playerId, modeId()));
    }

    private void recordWin(UUID playerId) {
        recordStat("win", playerId, () -> statsController().addWin(playerId, modeId()));
    }

    private void recordLoss(UUID playerId) {
        recordStat("loss", playerId, () -> statsController().addLoss(playerId, modeId()));
    }

    private void recordKill(UUID playerId) {
        recordStat("kill", playerId, () -> statsController().addKill(playerId, modeId()));
    }

    private void recordDeath(UUID playerId) {
        recordStat("death", playerId, () -> statsController().addDeath(playerId, modeId()));
    }

    private void recordStat(String statName, UUID playerId, Runnable action) {
        try {
            action.run();
            plugin.getLogger().info("[Stats] +" + statName + " player=" + playerId + " mode=" + modeId());
        } catch (Exception ex) {
            plugin.getLogger().severe("[Stats] Impossible d'enregistrer " + statName + " pour " + playerId + " en mode " + modeId() + ": " + ex.getMessage());
            ex.printStackTrace();
        }
    }

    private void broadcast(String message) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.sendMessage(prefix() + message);
        }
    }

    private String prefix() {
        return color(plugin.getConfig().getString("messages.prefix", "&6&lORICUBE &8» &f"));
    }

    private String message(String key) {
        return plugin.getConfig().getString("messages." + key, key);
    }

    private String color(String input) {
        return ChatColor.translateAlternateColorCodes('&', input == null ? "" : input);
    }

    private void clearBossBar() {
        if (bossBar != null) {
            bossBar.removeAll();
            bossBar = null;
        }
    }

    private void stopTask(BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }
}
