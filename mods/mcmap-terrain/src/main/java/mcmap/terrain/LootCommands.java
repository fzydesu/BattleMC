package mcmap.terrain;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import java.util.Arrays;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemStack;

final class LootCommands {
    private static final String[] CATEGORIES = {"gun", "ammo", "attachment", "heal", "melee", "throwable"};
    private static final String[] RANKS = {"s", "a", "b", "c"};

    private LootCommands() {}

    static void addTo(LiteralArgumentBuilder<CommandSourceStack> loot) {
        loot.then(Commands.literal("drop").executes(context -> showDrop(context.getSource()))
                .then(Commands.argument("percent", DoubleArgumentType.doubleArg(0, 100)).executes(context -> {
                    profile(context).setDropPercent(DoubleArgumentType.getDouble(context, "percent"));
                    return showDrop(context.getSource());
                })))
            .then(weightGroup("categories", CATEGORIES, true))
            .then(weightGroup("tiers", RANKS, false))
            .then(Commands.literal("weight").then(Commands.argument("item", ResourceLocationArgument.id())
                .executes(context -> itemWeight(context, false))
                .then(weightArgument("value").executes(context -> itemWeight(context, true)))))
            .then(Commands.literal("rank").then(rankArgument()))
            .then(Commands.literal("roll").executes(context -> roll(context.getSource())))
            .then(Commands.literal("pair").executes(context -> pair(context.getSource())))
            .then(Commands.literal("pickup").executes(context -> LootPickup.take(context.getSource())));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> weightGroup(String name, String[] labels, boolean category) {
        var command = Commands.literal(name).executes(context -> showWeights(context.getSource(), category, labels));
        var argument = weightArgument(labels[labels.length - 1]).executes(context -> {
            int[] weights = Arrays.stream(labels).mapToInt(label -> IntegerArgumentType.getInteger(context, label)).toArray();
            if (Arrays.stream(weights).sum() == 0) {
                return failure(context.getSource(), ArenaMessages.text("loot_weight_required"));
            }
            profile(context).setWeights(category, weights);
            return showWeights(context.getSource(), category, labels);
        });
        for (int i = labels.length - 2; i >= 0; i--) {
            argument = weightArgument(labels[i]).then(argument);
        }
        return command.then(argument);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, Integer> weightArgument(String name) {
        return Commands.argument(name, IntegerArgumentType.integer(0, ArenaLoot.MAX_WEIGHT));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, net.minecraft.resources.ResourceLocation>
            rankArgument() {
        var item = Commands.argument("item", ResourceLocationArgument.id()).executes(context -> itemRank(context, -1));
        for (int i = 0; i < RANKS.length; i++) {
            int rank = i;
            item.then(Commands.literal(RANKS[i]).executes(context -> itemRank(context, rank)));
        }
        return item;
    }

    private static int itemWeight(CommandContext<CommandSourceStack> context, boolean setting) {
        String id = ResourceLocationArgument.getId(context, "item").toString();
        var loot = profile(context);
        if (!loot.knowsItem(id)) {
            return failure(context.getSource(), ArenaMessages.text("loot_unknown_item", id));
        }
        if (setting) {
            loot.setWeight(id, IntegerArgumentType.getInteger(context, "value"));
        }
        return success(context.getSource(), ArenaMessages.text("loot_weight_value", id, loot.weight(id)));
    }

    private static int itemRank(CommandContext<CommandSourceStack> context, int rank) {
        String id = ResourceLocationArgument.getId(context, "item").toString();
        if (!ArenaLootCatalog.WEAPONS.contains(id)) {
            return failure(context.getSource(), ArenaMessages.text("loot_unknown_weapon", id));
        }
        var loot = profile(context);
        if (rank >= 0) {
            if (ArenaLootCatalog.GUNS.containsKey(id)) {
                loot.setRank(id, rank);
            } else if (rank != ArenaLootCatalog.MELEE_RANK) {
                return failure(context.getSource(), ArenaMessages.text("loot_melee_fixed"));
            }
        }
        return success(context.getSource(), ArenaMessages.text("loot_rank_value", id, RANKS[loot.rank(id)]));
    }

    private static int showWeights(CommandSourceStack source, boolean category, String[] labels) {
        int[] weights = ArenaLoot.get(source.getLevel()).weights(category);
        return success(source, ArenaMessages.text("loot_weights", String.join(" / ", labels), Arrays.toString(weights)));
    }

    private static int showDrop(CommandSourceStack source) {
        return success(source, ArenaMessages.text("loot_drop_value", ArenaLoot.get(source.getLevel()).dropPercent()));
    }

    private static int roll(CommandSourceStack source) {
        if (!(source.getEntity() instanceof Display.ItemDisplay display) || !display.getTags().contains("mcb_main")) {
            return 0;
        }
        ItemStack stack = ArenaTerrain.get(source.getLevel()).loot(source.getLevel()).roll(source.getLevel().getRandom());
        return display.getSlot(0).set(stack) && !stack.isEmpty() ? (ArenaLoot.pairedAmmo(stack).isEmpty() ? 1 : 2) : 0;
    }

    private static int pair(CommandSourceStack source) {
        if (!(source.getEntity() instanceof Display.ItemDisplay extra) || !extra.getTags().contains("mcb_extra")) {
            return 0;
        }
        var main = LootPickup.display(source, "mcb_main", 0.04);
        ItemStack stack = main == null ? ItemStack.EMPTY : ArenaLoot.pairedAmmo(main.getSlot(0).get());
        return !stack.isEmpty() && extra.getSlot(0).set(stack) ? 1 : 0;
    }

    private static ArenaLoot profile(CommandContext<CommandSourceStack> context) {
        return ArenaLoot.get(context.getSource().getLevel());
    }

    private static int success(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static int failure(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}
