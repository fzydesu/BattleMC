package mcmap.terrain;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.scores.Team;

/** Temporary world settings, including the previous values needed after a restart. */
final class MatchWorldRules {
    private final Map<String, Team.Visibility> previousNameTags = new LinkedHashMap<>();
    private final Map<String, Boolean> previousFriendlyFire = new LinkedHashMap<>();
    private Difficulty previousDifficulty;
    private boolean previousNaturalRegeneration;
    private Boolean previousMobSpawning;
    private boolean matchRulesApplied;

    boolean applied() {
        return matchRulesApplied;
    }

    void apply(MinecraftServer server, List<String> teams, boolean friendlyFire) {
        var regeneration = server.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION);
        var mobSpawning = server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING);
        if (previousDifficulty == null) {
            previousDifficulty = server.getWorldData().getDifficulty();
            previousNaturalRegeneration = regeneration.get();
        }
        if (previousMobSpawning == null) {
            previousMobSpawning = mobSpawning.get();
        }
        // Player explosions scale with difficulty and deal zero damage on Peaceful.
        server.setDifficulty(Difficulty.NORMAL, true);
        regeneration.set(false, server);
        mobSpawning.set(false, server);
        for (String name : teams) {
            var team = server.getScoreboard().getPlayerTeam(name);
            if (team != null) {
                previousNameTags.putIfAbsent(name, team.getNameTagVisibility());
                team.setNameTagVisibility(Team.Visibility.NEVER);
                previousFriendlyFire.putIfAbsent(name, team.isAllowFriendlyFire());
                team.setAllowFriendlyFire(friendlyFire);
            }
        }
        matchRulesApplied = true;
    }

    void restore(MinecraftServer server) {
        if (previousDifficulty != null) {
            server.setDifficulty(previousDifficulty, true);
            server.getGameRules().getRule(GameRules.RULE_NATURAL_REGENERATION)
                .set(previousNaturalRegeneration, server);
            previousDifficulty = null;
        }
        if (previousMobSpawning != null) {
            server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(previousMobSpawning, server);
            previousMobSpawning = null;
        }
        previousNameTags.forEach((name, visibility) -> {
            var team = server.getScoreboard().getPlayerTeam(name);
            if (team != null) {
                team.setNameTagVisibility(visibility);
            }
        });
        previousFriendlyFire.forEach((name, allowed) -> {
            var team = server.getScoreboard().getPlayerTeam(name);
            if (team != null) team.setAllowFriendlyFire(allowed);
        });
        previousFriendlyFire.clear();
        previousNameTags.clear();
        matchRulesApplied = false;
    }

    void save(CompoundTag root) {
        if (previousDifficulty != null) {
            root.putInt("PreviousDifficulty", previousDifficulty.getId());
            root.putBoolean("PreviousNaturalRegeneration", previousNaturalRegeneration);
        }
        if (previousMobSpawning != null) {
            root.putBoolean("PreviousMobSpawning", previousMobSpawning);
        }
        var nameTags = new CompoundTag();
        previousNameTags.forEach((name, visibility) -> nameTags.putString(name, visibility.name()));
        root.put("PreviousNameTags", nameTags);
        var friendly = new CompoundTag();
        previousFriendlyFire.forEach(friendly::putBoolean);
        root.put("PreviousFriendlyFire", friendly);
    }

    void load(CompoundTag root) {
        if (root.contains("PreviousDifficulty", Tag.TAG_INT)) {
            previousDifficulty = Difficulty.byId(root.getInt("PreviousDifficulty"));
            previousNaturalRegeneration = root.getBoolean("PreviousNaturalRegeneration");
        }
        if (root.contains("PreviousMobSpawning", Tag.TAG_BYTE)) {
            previousMobSpawning = root.getBoolean("PreviousMobSpawning");
        }
        var nameTags = root.getCompound("PreviousNameTags");
        for (String name : nameTags.getAllKeys()) {
            for (var visibility : Team.Visibility.values()) {
                if (nameTags.getString(name).equals(visibility.name())) {
                    previousNameTags.put(name, visibility);
                }
            }
        }
        var friendly = root.getCompound("PreviousFriendlyFire");
        friendly.getAllKeys().forEach(name -> previousFriendlyFire.put(name, friendly.getBoolean(name)));
    }
}
