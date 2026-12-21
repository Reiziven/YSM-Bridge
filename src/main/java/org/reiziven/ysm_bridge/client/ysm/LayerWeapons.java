package org.reiziven.ysm_bridge.client.ysm;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Some mobs carry their sword only as a model layer (Seven Deadly Sins: Estarossa's Rebellion),
 * so getMainHandItem() is empty and YSM sees a bare hand. This mirrors the mod's own rule:
 * a layer whose geo name equals an item id in the entity's namespace and that item is a sword.
 * Everything is reflective, so nothing here is compiled against that mod. Entities without a
 * def().parsedLayers() API are left untouched.
 *
 * The result is cached per entity and the SAME stack instance is returned every frame, so the
 * renderer can compare it with what the proxy already holds and avoid swapping items per frame.
 */
final class LayerWeapons {
    private static final Map<LivingEntity, ItemStack> CACHE = new WeakHashMap<>();

    private LayerWeapons() {
    }

    /** @return the sword the model layer stands for, or EMPTY. Never null. */
    // PORT: Some mobs draw their sword as a model layer only. Return the same cached stack each frame.
    static ItemStack displayWeapon(LivingEntity entity) {
        ItemStack weapon = CACHE.get(entity);
        if (weapon == null) {
            weapon = resolve(entity);
            if (weapon == null) {
                return ItemStack.EMPTY; // definition not ready yet, try again next frame
            }
            CACHE.put(entity, weapon);
        }
        return weapon;
    }

    static void clear() {
        CACHE.clear();
    }

    /** @return the sword, EMPTY when none applies, or null when the entity is not ready yet. */
    // PORT: Reflects into another mod (def, parsedLayers, geo). Verify on the new version.
    private static ItemStack resolve(LivingEntity entity) {
        try {
            Object def = entity.getClass().getMethod("def").invoke(entity);
            if (def == null) {
                return null;
            }
            Object layers = def.getClass().getMethod("parsedLayers").invoke(def);
            if (!(layers instanceof List<?> list)) {
                return ItemStack.EMPTY;
            }
            ResourceLocation typeId = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
            for (Object layer : list) {
                Object geo = layer.getClass().getMethod("geo").invoke(layer);
                if (!(geo instanceof String name) || name.isEmpty()) {
                    continue;
                }
                ResourceLocation id = ResourceLocation.tryParse(typeId.getNamespace() + ":" + name.toLowerCase());
                if (id == null) {
                    continue;
                }
                Item item = BuiltInRegistries.ITEM.get(id);
                if (item instanceof SwordItem || item.getClass().getSimpleName().contains("Sword")) {
                    return new ItemStack(item);
                }
            }
            return ItemStack.EMPTY;
        } catch (ReflectiveOperationException | RuntimeException error) {
            return ItemStack.EMPTY;
        }
    }
}
