package org.reiziven.ysm_bridge.item;

import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.event.BuildCreativeModeTabContentsEvent;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;
import org.reiziven.ysm_bridge.ysm_bridge;

/**
 * Item registry of the bridge. The only item is the model manager that opens the menu.
 * It appears in its own creative tab (YSM Bridge) and in the Tools & Utilities tab.
 */
public final class ModItems {
    private static final DeferredRegister<Item> ITEMS = DeferredRegister.create(ForgeRegistries.ITEMS, ysm_bridge.MODID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ysm_bridge.MODID);

    public static final RegistryObject<Item> MODEL_MANAGER = ITEMS.register("model_manager",
            () -> new ModelManagerItem(new Item.Properties().stacksTo(1)));

    public static final RegistryObject<CreativeModeTab> BRIDGE_TAB = TABS.register("ysm_bridge",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.ysm_bridge"))
                    .icon(() -> new ItemStack(MODEL_MANAGER.get()))
                    .displayItems((parameters, output) -> output.accept(MODEL_MANAGER.get()))
                    .build());

    private ModItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
        TABS.register(modEventBus);
        modEventBus.addListener(ModItems::addToCreativeTab);
    }

    private static void addToCreativeTab(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(MODEL_MANAGER);
        }
    }
}
