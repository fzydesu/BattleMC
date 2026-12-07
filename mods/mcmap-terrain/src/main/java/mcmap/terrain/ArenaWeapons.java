package mcmap.terrain;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.TridentItem;
import net.minecraftforge.registries.ForgeRegistries;

final class ArenaWeapons {
    private enum Slot {
        PRIMARY(2), SECONDARY(1);

        final int capacity;

        Slot(int capacity) {
            this.capacity = capacity;
        }
    }

    private ArenaWeapons() {}

    static boolean isGun(ItemStack stack) {
        var tag = stack.getTag();
        if (tag == null || !tag.contains("GunId")) return false;
        var id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        return id != null && id.getNamespace().equals("tacz");
    }

    static boolean canCarry(ServerPlayer player, ItemStack candidate) {
        Slot slot = slot(candidate);
        if (slot == null) {
            return true;
        }
        int count = candidate.getCount();
        var inventory = player.getInventory();
        for (int index = 0; index < inventory.getContainerSize(); index++) {
            ItemStack stack = inventory.getItem(index);
            if (slot(stack) == slot) {
                count += stack.getCount();
            }
        }
        ItemStack carried = player.containerMenu.getCarried();
        return count + (slot(carried) == slot ? carried.getCount() : 0) <= slot.capacity;
    }

    static void enforce(ServerPlayer player) {
        int[] counts = new int[Slot.values().length];
        var inventory = player.getInventory();
        boolean removed = false;
        for (int index = 0; index < inventory.getContainerSize(); index++) {
            removed |= dropOverflow(player, inventory.getItem(index), counts);
        }
        removed |= dropOverflow(player, player.containerMenu.getCarried(), counts);
        if (removed) {
            inventory.setChanged();
            player.containerMenu.broadcastChanges();
            showLimit(player);
        }
    }

    private static boolean dropOverflow(ServerPlayer player, ItemStack stack, int[] counts) {
        Slot slot = slot(stack);
        if (slot == null) {
            return false;
        }
        int index = slot.ordinal();
        int allowed = Math.min(stack.getCount(), slot.capacity - counts[index]);
        counts[index] += allowed;
        if (allowed == stack.getCount()) {
            return false;
        }
        player.drop(stack.split(stack.getCount() - allowed), false);
        return true;
    }

    static void showLimit(ServerPlayer player) {
        player.displayClientMessage(Component.literal(ArenaMessages.text("loot_carry_limit")), true);
    }

    private static Slot slot(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        if (stack.getItem() instanceof SwordItem || stack.getItem() instanceof AxeItem
                || stack.getItem() instanceof TridentItem) {
            return Slot.SECONDARY;
        }
        var id = ForgeRegistries.ITEMS.getKey(stack.getItem());
        if (id != null && "lrtactical:melee".equals(id.toString())) {
            return Slot.SECONDARY;
        }
        if (isGun(stack)) {
            var weapon = ArenaLootCatalog.GUNS.get(stack.getTag().getString("GunId"));
            return weapon != null && weapon.pistol() ? Slot.SECONDARY : Slot.PRIMARY;
        }
        return null;
    }
}
