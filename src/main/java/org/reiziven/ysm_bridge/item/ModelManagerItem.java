package org.reiziven.ysm_bridge.item;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.reiziven.ysm_bridge.network.MenuNetwork;

/**
 * Right-click to open the model manager menu. The menu data is sent by the server and the saved
 * settings are checked for operator permission on the server too, so the client cannot bypass it.
 */
public class ModelManagerItem extends Item {
    public ModelManagerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            return InteractionResultHolder.sidedSuccess(stack, true);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            if (serverPlayer.hasPermissions(2)) {
                MenuNetwork.openFor(serverPlayer);
            } else {
                serverPlayer.displayClientMessage(Component.translatable("message.ysm_bridge.no_permission"), true);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, false);
    }
}
