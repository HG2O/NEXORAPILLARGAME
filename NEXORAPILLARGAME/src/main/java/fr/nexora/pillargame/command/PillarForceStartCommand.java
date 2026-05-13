package fr.nexora.pillargame.command;

import fr.nexora.pillargame.game.PillarGameManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

public final class PillarForceStartCommand implements CommandExecutor {

    private final PillarGameManager manager;

    public PillarForceStartCommand(PillarGameManager manager) {
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        manager.forceStart();
        sender.sendMessage("PillarGame force start.");
        return true;
    }
}
