package org.reiziven.ysm_bridge.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.reiziven.ysm_bridge.network.MenuNetwork;

/**
 * /ysmbridge menu and /ysmmenu: open the model manager. Registered even without YSM so the command
 * always exists; operators only (permission level 2).
 */
public final class MenuCommand {
    private MenuCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ysmbridge")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("menu").executes(ctx -> open(ctx.getSource()))));
        LiteralArgumentBuilder<CommandSourceStack> alias = Commands.literal("ysmmenu")
                .requires(source -> source.hasPermission(2))
                .executes(ctx -> open(ctx.getSource()));
        dispatcher.register(alias);
    }

    private static int open(CommandSourceStack source) {
        ServerPlayer player;
        try {
            player = source.getPlayerOrException();
        } catch (Exception exception) {
            source.sendFailure(Component.translatable("message.ysm_bridge.player_only"));
            return 0;
        }
        MenuNetwork.openFor(player);
        return 1;
    }
}
