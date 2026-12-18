package mcmap.terrain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.registries.ForgeRegistries;

final class LootPickup {
    private static final ResourceLocation AMMO = ResourceLocation.tryBuild("tacz", "ammo");
    private static final ResourceLocation THROWABLE = ResourceLocation.tryBuild("lrtactical", "throwable");
    private static final ResourceLocation CONSUMABLE = ResourceLocation.tryBuild("lrtactical", "consumable");
    private static final int RADIUS = 4;

    private LootPickup() {}

    static boolean useBeforePickup(ItemStack stack) {
        if (stack.isEmpty()) return false;
        var item = stack.getItem();
        var id = ForgeRegistries.ITEMS.getKey(item);
        return THROWABLE.equals(id) || CONSUMABLE.equals(id) || item instanceof PotionItem
            || stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE);
    }

    static List<Display.ItemDisplay> nearby(Player player) {
        var displays = player.level().getEntitiesOfClass(Display.ItemDisplay.class, player.getBoundingBox().inflate(RADIUS),
            display -> isNearby(player, display));
        displays.sort(Comparator.comparingDouble((Display.ItemDisplay display) -> player.distanceToSqr(display))
            .thenComparingInt(Display.ItemDisplay::getId));
        return displays;
    }

    private static boolean isNearby(Player player, Display.ItemDisplay display) {
        return display.isAlive() && player.distanceToSqr(display) <= RADIUS * RADIUS
            && GroundLootDisplay.isPrimary(display) && !display.getSlot(0).get().isEmpty()
            && player.hasLineOfSight(display);
    }

    static void takeNearby(ServerPlayer player, int entityId) {
        if (!player.isAlive() || player.isSpectator() || !MatchManager.get(player.getServer().overworld()).limitsWeapons(player)
                || TerrainMod.isDowned(player)) return;
        if (player.serverLevel().getEntity(entityId) instanceof Display.ItemDisplay selected
                && selected.getTags().contains("mcb_main") && isNearby(player, selected)) {
            take(player.createCommandSourceStack().withPosition(selected.position()), selected);
        }
    }

    static int take(CommandSourceStack source) {
        return take(source, display(source, "mcb_main", 0.04));
    }

    static void takeClicked(ServerPlayer player, Interaction click) {
        var source = player.createCommandSourceStack().withPosition(click.position());
        take(source, display(source, "mcb_main", 0.04), click);
    }

    private static int take(CommandSourceStack source, Display.ItemDisplay main) {
        var pos = source.getPosition();
        var click = source.getLevel().getEntitiesOfClass(Interaction.class, AABB.ofSize(pos, 0.2, 0.2, 0.2),
            entity -> entity.getTags().contains("mcb_pickup") && entity.distanceToSqr(pos) <= 0.02 * 0.02)
            .stream().min(Comparator.comparingDouble(entity -> entity.distanceToSqr(pos))).orElse(null);
        return take(source, main, click);
    }

    private static int take(CommandSourceStack source, Display.ItemDisplay main, Interaction click) {
        var pos = source.getPosition();
        if (!(source.getEntity() instanceof ServerPlayer player) || !player.isAlive() || player.isSpectator()
                || player.serverLevel() != source.getLevel() || player.distanceToSqr(pos) > 25
                || TerrainMod.isDowned(player)) {
            return 0;
        }
        if (click == null || main == null || main.getSlot(0).get().isEmpty()) {
            return 0;
        }
        ItemStack item = main.getSlot(0).get();
        boolean ammoOnly = isAmmo(item);
        boolean bundle = click.getTags().contains("mcb_bundle");
        var extra = bundle ? display(source, "mcb_extra", 0.35) : null;
        if (bundle && (extra == null || !isAmmo(extra.getSlot(0).get()))) {
            return 0;
        }
        var inventory = player.getInventory();
        if (MatchManager.get(source.getServer().overworld()).limitsWeapons(player)
                && !ArenaWeapons.canCarry(player, item)) {
            ArenaWeapons.showLimit(player);
            return 0;
        }
        var slots = new ArrayList<ItemStack>(inventory.items.size());
        inventory.items.forEach(stack -> slots.add(stack.copy()));
        if (!ammoOnly) {
            int destination = inventory.selected;
            if (!slots.get(destination).isEmpty() && ArenaWeapons.isGun(item)) {
                destination = freeHotbarSlot(slots);
            }
            if (destination >= 0 && slots.get(destination).isEmpty()) {
                slots.set(destination, item.copy());
            } else if (!store(slots, item.copy(), inventory.getMaxStackSize())) {
                return full(player);
            }
        }
        if (ammoOnly || bundle) {
            ItemStack ammo = (ammoOnly ? item : extra.getSlot(0).get()).copy();
            if (ammo.hasTag() && ammo.getTag().contains(ArenaLoot.BUNDLE_ROUNDS_TAG, net.minecraft.nbt.Tag.TAG_INT)) {
                ammo.setCount(ammo.getTag().getInt(ArenaLoot.BUNDLE_ROUNDS_TAG));
                ammo.removeTagKey(ArenaLoot.BUNDLE_ROUNDS_TAG);
            }
            if (!store(slots, ammo, inventory.getMaxStackSize())) return full(player);
        }
        for (int slot = 0; slot < slots.size(); slot++) {
            if (!ItemStack.matches(inventory.items.get(slot), slots.get(slot))) inventory.items.set(slot, slots.get(slot));
        }
        main.discard();
        if (extra != null) {
            extra.discard();
        }
        click.discard();
        inventory.setChanged();
        player.displayClientMessage(Component.literal(ArenaMessages.text("loot_picked_up")), true);
        return 1;
    }

    private static int full(ServerPlayer player) {
        player.displayClientMessage(ArenaMessages.component("loot_inventory_full"), true);
        return 0;
    }

    static Display.ItemDisplay display(CommandSourceStack source, String tag, double radius) {
        var pos = source.getPosition();
        double size = 2 * (radius + 0.01);
        return source.getLevel().getEntitiesOfClass(Display.ItemDisplay.class, AABB.ofSize(pos, size, size, size),
            display -> display.getTags().contains(tag) && display.distanceToSqr(pos) <= radius * radius)
            .stream().min(Comparator.comparingDouble(display -> display.distanceToSqr(pos))).orElse(null);
    }

    private static boolean isAmmo(ItemStack stack) {
        return !stack.isEmpty() && AMMO.equals(ForgeRegistries.ITEMS.getKey(stack.getItem()));
    }

    private static int freeHotbarSlot(List<ItemStack> slots) {
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (slots.get(slot).isEmpty()) return slot;
        }
        return -1;
    }

    private static boolean store(List<ItemStack> slots, ItemStack item, int inventoryMax) {
        int max = Math.min(inventoryMax, item.getMaxStackSize());
        for (ItemStack slot : slots) {
            if (ItemStack.isSameItemSameTags(slot, item)) {
                int amount = Math.min(item.getCount(), Math.max(0, max - slot.getCount()));
                slot.grow(amount);
                item.shrink(amount);
            }
            if (item.isEmpty()) return true;
        }
        for (int i = 0; i < slots.size() && !item.isEmpty(); i++) {
            int slot = (i + Inventory.getSelectionSize()) % slots.size();
            if (slots.get(slot).isEmpty()) slots.set(slot, item.split(max));
        }
        return item.isEmpty();
    }
}
