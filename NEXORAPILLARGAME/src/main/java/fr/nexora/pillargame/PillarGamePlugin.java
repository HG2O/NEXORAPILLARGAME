package fr.nexora.pillargame;

import fr.nexora.network.paper.Main;
import fr.nexora.pillargame.command.PillarForceStartCommand;
import fr.nexora.pillargame.game.PillarGameManager;
import fr.nexora.pillargame.listener.PillarGameListener;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

public final class PillarGamePlugin extends JavaPlugin {

    private PillarGameManager manager;
    private YamlConfiguration suddenDeathConfig;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        saveResource("sudden-death.yml", false);
        suddenDeathConfig = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "sudden-death.yml"));

        Plugin corePlugin = getServer().getPluginManager().getPlugin("OricubeCore");
        if (!(corePlugin instanceof Main core)) {
            throw new IllegalStateException("OricubeCore is not loaded.");
        }

        manager = new PillarGameManager(this, core, suddenDeathConfig);

        getServer().getPluginManager().registerEvents(new PillarGameListener(manager), this);

        PluginCommand command = getCommand("pgforcestart");
        if (command != null) {
            command.setExecutor(new PillarForceStartCommand(manager));
        }

        manager.startLobbyLoop();
        getLogger().info("OricubePillargame enabled.");
    }

    @Override
    public void onDisable() {
        if (manager != null) {
            manager.shutdown();
        }
    }
}
