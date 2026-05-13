package fr.nexora.pillargame.listener;

import fr.nexora.pillargame.game.PillarGameManager;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public final class PillarGameListener implements Listener {

    private final PillarGameManager manager;

    public PillarGameListener(PillarGameManager manager) {
        this.manager = manager;
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onMove(PlayerMoveEvent event) {
        manager.handleMove(event.getPlayer(), event.getTo());
    }


    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }

        if (!manager.canTakeDamage()) {
            event.setCancelled(true);
            return;
        }

        Player attacker = null;
        if (event.getDamager() instanceof Player directPlayer) {
            attacker = directPlayer;
        } else if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            attacker = shooter;
        }

        if (attacker != null) {
            if (!manager.canPvp()) {
                event.setCancelled(true);
                return;
            }
            manager.registerAttack(victim, attacker);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        manager.handleDeath(player, player.getKiller());
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setDeathMessage(null);
        player.spigot().respawn();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        manager.handleQuit(event.getPlayer());
    }


    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGHEST)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player && !manager.canTakeDamage()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onVoidDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.VOID && manager.isAlive(player)) {
            event.setCancelled(true);
            manager.eliminate(player, player.getKiller());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (event.getPlayer().getGameMode() == GameMode.SPECTATOR) {
            event.setCancelled(true);
            return;
        }
        if (manager.isBuildTracked() && event.getBlockPlaced().getType() != Material.BEDROCK) {
            manager.trackPlacedBlock(event.getBlockPlaced());
        }
    }


    @EventHandler(ignoreCancelled = true)
    public void onMultiPlace(BlockMultiPlaceEvent event) {
        if (event.getPlayer().getGameMode() == GameMode.SPECTATOR) {
            event.setCancelled(true);
            return;
        }
        if (!manager.isBuildTracked()) {
            return;
        }
        event.getReplacedBlockStates().forEach(state -> {
            Block block = state.getBlock();
            if (block.getType() != Material.BEDROCK) {
                manager.trackPlacedBlock(block);
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (!manager.isBuildTracked()) {
            return;
        }
        manager.trackPlacedBlock(event.getBlock());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (!manager.isBuildTracked()) {
            return;
        }
        BlockFace face = event.getBlockFace();
        Block target = event.getBlockClicked().getRelative(face);
        manager.trackPlacedBlock(target);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLiquidFlow(BlockFromToEvent event) {
        Material type = event.getBlock().getType();
        if (!manager.isBuildTracked()) {
            return;
        }
        if (type == Material.WATER || type == Material.LAVA) {
            event.setCancelled(true);
        }
    }
}
