package mcmap.terrain;

import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.alchemy.Potions;

final class ArenaHealth {
    private static final float ROUND_HEALTH = 100;
    private static final UUID ROUND_HEALTH_MODIFIER = UUID.fromString("e84dc661-1c19-4a49-9bd1-501d326abcb2");

    private ArenaHealth() {}

    static void enter(ServerPlayer player) {
        var health = player.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && health.getModifier(ROUND_HEALTH_MODIFIER) == null) {
            // Save the modifier with the player so Minecraft can load the full health value after reconnecting.
            health.addPermanentModifier(new AttributeModifier(ROUND_HEALTH_MODIFIER, "Broville round health",
                ROUND_HEALTH / player.getMaxHealth() - 1, AttributeModifier.Operation.MULTIPLY_TOTAL));
            player.setHealth(ROUND_HEALTH);
        }
    }

    static void leave(ServerPlayer player) {
        var health = player.getAttribute(Attributes.MAX_HEALTH);
        if (health != null && health.getModifier(ROUND_HEALTH_MODIFIER) != null) {
            health.removeModifier(ROUND_HEALTH_MODIFIER);
            player.setHealth(player.getMaxHealth());
        }
    }

    static void restoreHunger(ServerPlayer player) {
        var food = player.getFoodData();
        if (food.needsFood()) {
            food.setFoodLevel(food.getFoodLevel() + 1);
        }
    }

    static ItemStack potion() {
        var potion = PotionUtils.setPotion(new ItemStack(Items.POTION), Potions.HEALING);
        // Drinking applies both instant effects separately: 4 HP from the base and 16 HP from level III.
        PotionUtils.setCustomEffects(potion, List.of(new MobEffectInstance(MobEffects.HEAL, 1, 2)));
        potion.setHoverName(ArenaMessages.component("loot_medical_potion"));
        return potion;
    }
}
