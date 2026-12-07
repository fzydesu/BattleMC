package mcmap.terrain;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.ScoreContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.loading.FMLPaths;

final class ArenaMessages {
    private static final String FILE_NAME = "mcmap-messages.json";
    private static final ResourceLocation STORAGE = ResourceLocation.tryBuild("mcmap", "messages");
    private static final ResourceLocation INSTALL_SIGNS = ResourceLocation.tryBuild("mcmap_lobby", "install_signs");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([0-9]{1,2})}");
    private static final String[] TEAMS = {"red", "yellow", "blue", "green"};
    private static final Map<String, String> DEFAULTS = readDefaults();
    private static volatile Map<String, String> active = DEFAULTS;

    private ArenaMessages() {}

    static boolean load() {
        Path path = FMLPaths.CONFIGDIR.get().resolve(FILE_NAME);
        try {
            if (Files.notExists(path)) {
                try (var defaultFile = ArenaMessages.class.getResourceAsStream("/" + FILE_NAME)) {
                    Files.copy(defaultFile, path);
                }
            }
            try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                var values = new HashMap<>(DEFAULTS);
                readStrings(JsonParser.parseReader(reader).getAsJsonObject(), values);
                active = Map.copyOf(values);
            }
            return true;
        } catch (IOException | IllegalStateException | com.google.gson.JsonParseException error) {
            TerrainMod.LOGGER.warn("Cannot load {}", path, error);
            return false;
        }
    }

    static Map<String, String> current() {
        return active;
    }

    static String text(String key, Object... arguments) {
        return component(key, arguments).getString();
    }

    static MutableComponent component(String key, Object... arguments) {
        String template = active.getOrDefault(key, key);
        var result = Component.empty();
        var matcher = PLACEHOLDER.matcher(template);
        int cursor = 0;
        while (matcher.find()) {
            result.append(template.substring(cursor, matcher.start()));
            int index = Integer.parseInt(matcher.group(1));
            if (index >= arguments.length) {
                result.append(matcher.group());
            } else if (arguments[index] instanceof Component argument) {
                result.append(argument.copy());
            } else {
                result.append(String.valueOf(arguments[index]));
            }
            cursor = matcher.end();
        }
        return result.append(template.substring(cursor));
    }

    static void sync(MinecraftServer server) {
        var storage = new CompoundTag();
        active.forEach((key, value) -> put(storage, key, Component.literal(value)));
        put(storage, "lobby_load_done", component("lobby_load_done",
            score("#auto", "mcb_lobby"), score("$rolled", "mcb_test"), score("$spawned", "mcb_test")));
        put(storage, "loot_roll_result", component("loot_roll_result", score("$rolled", "mcb_test"), score("$spawned", "mcb_test")));
        put(storage, "point_xray_marker", component("point_xray_marker").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
        sign(storage, "sign_select", "sign_select", ChatFormatting.GOLD, "map/next", component("sign_current").withStyle(ChatFormatting.AQUA));
        sign(storage, "sign_load", "sign_load", ChatFormatting.GREEN, "map/load", Component.empty());
        sign(storage, "sign_start", "sign_start", ChatFormatting.GREEN, "round/start", component("sign_host").withStyle(ChatFormatting.GRAY));
        for (String team : TEAMS) {
            var name = component("team_" + team);
            var scoreboardTeam = server.getScoreboard().getPlayerTeam("mcb_" + team);
            if (scoreboardTeam != null) {
                scoreboardTeam.setDisplayName(name);
            }
            put(storage, "team_already_" + team, component("team_already", name));
            put(storage, "team_joined_" + team, component("team_joined", name));
            sign(storage, "sign_team_" + team, "sign_join", ChatFormatting.getByName(team), "team/" + team,
                component("sign_team_open").withStyle(ChatFormatting.GRAY), name);
        }
        for (char arena = 'A'; arena <= 'F'; arena++) {
            put(storage, "sign_current_" + Character.toLowerCase(arena),
                component("sign_current_arena", arena).withStyle(ChatFormatting.AQUA));
        }
        server.getCommandStorage().set(STORAGE, storage);
    }

    static void refreshSigns(MinecraftServer server) {
        var functions = server.getFunctions();
        functions.get(INSTALL_SIGNS).ifPresent(function -> functions.execute(function,
            functions.getGameLoopSender().withLevel(server.overworld()).withSuppressedOutput()));
    }

    static int givePointTool(ServerPlayer player) {
        var tool = new ItemStack(Items.WARPED_FUNGUS_ON_A_STICK);
        tool.getOrCreateTag().putBoolean("McbPointTool", true);
        tool.setHoverName(component("point_tool_name").withStyle(style -> style.withColor(ChatFormatting.AQUA).withItalic(false)));
        var lore = new ListTag();
        lore.add(StringTag.valueOf(Component.Serializer.toJson(
            component("point_tool_lore").withStyle(style -> style.withColor(ChatFormatting.GRAY).withItalic(false)))));
        tool.getOrCreateTagElement("display").put("Lore", lore);
        if (!player.addItem(tool)) {
            player.drop(tool, false);
        }
        return 1;
    }

    private static void sign(CompoundTag storage, String key, String label, ChatFormatting color, String action,
            Component second, Object... arguments) {
        var actionLabel = component(label, arguments).withStyle(style -> style.withColor(color)
            .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/function mcmap_lobby:" + action)));
        var lines = new ListTag();
        for (Component line : new Component[]{actionLabel, second, Component.empty(), Component.empty()}) {
            lines.add(StringTag.valueOf(Component.Serializer.toJson(line)));
        }
        storage.put(key, lines);
    }

    private static void put(CompoundTag storage, String key, Component label) {
        storage.putString(key, Component.Serializer.toJson(label));
    }

    private static Component score(String name, String objective) {
        return MutableComponent.create(new ScoreContents(name, objective));
    }

    private static Map<String, String> readDefaults() {
        try (var reader = new InputStreamReader(ArenaMessages.class.getResourceAsStream("/" + FILE_NAME), StandardCharsets.UTF_8)) {
            var values = new HashMap<String, String>();
            readStrings(JsonParser.parseReader(reader).getAsJsonObject(), values);
            return Map.copyOf(values);
        } catch (IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    private static void readStrings(JsonObject source, Map<String, String> target) {
        for (var entry : source.entrySet()) {
            var value = entry.getValue();
            if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
                throw new IllegalStateException("Expected a string for " + entry.getKey());
            }
            target.put(entry.getKey(), value.getAsString());
        }
    }
}
