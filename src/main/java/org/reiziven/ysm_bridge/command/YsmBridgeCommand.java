package org.reiziven.ysm_bridge.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.reiziven.ysm_bridge.ysm.YsmAccess;

import java.util.Collection;
import java.util.List;

/**
 * /ysmbridge commands. This class is only registered when YSM is present.
 */
public final class YsmBridgeCommand {
    private YsmBridgeCommand() {
    }

    // PORT: Operator command (permission level 2): list, get, set. Registered only when YSM is loaded.
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("ysmbridge")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("list")
                        .executes(ctx -> listAll(ctx.getSource()))
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .executes(ctx -> listFor(ctx.getSource(),
                                        EntityArgument.getEntity(ctx, "entity")))))
                .then(Commands.literal("get")
                        .then(Commands.argument("entity", EntityArgument.entity())
                                .executes(ctx -> get(ctx.getSource(),
                                        EntityArgument.getEntity(ctx, "entity")))))
                .then(Commands.literal("set")
                        .then(Commands.argument("targets", EntityArgument.entities())
                                .then(Commands.argument("model", StringArgumentType.string())
                                        .suggests((ctx, builder) ->
                                                SharedSuggestionProvider.suggest(YsmAccess.listAllModels(), builder))
                                        .executes(ctx -> set(ctx.getSource(),
                                                EntityArgument.getEntities(ctx, "targets"),
                                                StringArgumentType.getString(ctx, "model")))))));
    }

    private static int listAll(CommandSourceStack source) {
        List<String> models = YsmAccess.listAllModels();
        source.sendSuccess(() -> Component.literal("YSM models on server (" + models.size() + "): "
                + (models.isEmpty() ? "none" : String.join(", ", models))), false);
        return models.size();
    }

    private static int listFor(CommandSourceStack source, Entity entity) {
        ResourceLocation type = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        List<String> models = YsmAccess.listModelsFor(entity);
        source.sendSuccess(() -> Component.literal("Models usable by " + type + " (" + models.size() + "): "
                + (models.isEmpty() ? "none" : String.join(", ", models))), false);
        return models.size();
    }

    private static int get(CommandSourceStack source, Entity entity) {
        String current = YsmAccess.getModel(entity).orElse(null);
        source.sendSuccess(() -> Component.literal(entity.getDisplayName().getString() + ": "
                + (current == null ? "no YSM model assigned" : current)), false);
        return current == null ? 0 : 1;
    }

    private static int set(CommandSourceStack source, Collection<? extends Entity> targets, String modelId) {
        if (!YsmAccess.modelExists(modelId)) {
            source.sendFailure(Component.literal("Unknown YSM model: " + modelId));
            return 0;
        }

        int assigned = 0;
        int unsupported = 0;
        int incompatible = 0;
        int failed = 0;

        for (Entity entity : targets) {
            YsmAccess.AssignmentResult result = YsmAccess.assignModelDetailed(entity, modelId);
            switch (result) {
                case ASSIGNED -> assigned++;
                case UNSUPPORTED -> unsupported++;
                case INCOMPATIBLE -> incompatible++;
                case FAILED -> failed++;
            }
        }

        if (assigned == 0) {
            source.sendFailure(Component.literal("YSM Bridge assigned the model to 0 entities. "
                    + "Unsupported: " + unsupported + ", incompatible model/entity pair: " + incompatible
                    + ", capability or assignment failure: " + failed + "."));
            return 0;
        }

        final int total = assigned;
        final int skippedUnsupported = unsupported;
        final int skippedIncompatible = incompatible;
        final int skippedFailed = failed;
        source.sendSuccess(() -> Component.literal("Assigned YSM model " + modelId + " to " + total
                + " entit" + (total == 1 ? "y" : "ies") + ". Not assigned — unsupported: "
                + skippedUnsupported + ", incompatible: " + skippedIncompatible + ", failed: " + skippedFailed + "."), true);
        return total;
    }
}
