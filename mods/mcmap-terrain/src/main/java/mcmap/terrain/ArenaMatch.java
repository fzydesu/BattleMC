package mcmap.terrain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.scores.Team;
import net.minecraftforge.event.entity.living.LivingDamageEvent;

final class ArenaMatch extends SavedData {
    static final BlockPos LOBBY_START_SIGN = new BlockPos(1218, 70, 808);
    private static final Vec3 LOBBY_SIGN = Vec3.atCenterOf(LOBBY_START_SIGN);
    private static final int LOBBY_RADIUS = 32;
    private static final Set<String> TEAMS = Set.of("mcb_red", "mcb_yellow", "mcb_blue", "mcb_green");
    static final String VOICE_LOBBY = "lobby";
    static final String VOICE_SPECTATORS = "spectators";
    private static final ResourceLocation STOP_LOOT = ResourceLocation.tryBuild("mcmap_b", "round/stop");
    private static final int COUNTDOWN = 100;
    private static final int DISCONNECT_GRACE = 1200;
    private static final int SHRINK_WARNING_SECONDS = 10;
    private static final int SHRINK_GLOW_TICKS = 200;
    private static final int[][] SHRINKS = {{120, 300, 256}, {360, 480, 144}, {540, 660, 80}, {720, 840, 0}};

    private static final class Participant {
        final String team;
        String name;
        int kills;
        final ArenaDowned downed = new ArenaDowned();
        boolean eliminated;
        boolean entered;
        boolean airborne;
        int offlineTicks;
        Vec3 deathPosition;
        ServerPlayer hudPlayer;
        ServerPlayer borderSentTo;
        MobEffectInstance appliedGlow;

        Participant(String team, String name) {
            this.team = team;
            this.name = name;
        }
    }

    private record Kill(String attacker, String victim, double distance) {
        private CompoundTag save() {
            var tag = new CompoundTag();
            tag.putString("Attacker", attacker);
            tag.putString("Victim", victim);
            tag.putDouble("Distance", distance);
            return tag;
        }

        private static Kill load(CompoundTag tag) {
            return new Kill(tag.getString("Attacker"), tag.getString("Victim"), tag.getDouble("Distance"));
        }
    }

    private final Map<UUID, Participant> participants = new LinkedHashMap<>();
    private final Set<UUID> pendingReturn = new LinkedHashSet<>();
    private final Map<String, Team.Visibility> previousNameTags = new LinkedHashMap<>();
    private final ArenaScoreboard sidebar = new ArenaScoreboard();
    private final ArenaAirdrops airdrops = new ArenaAirdrops();
    private boolean active;
    private boolean testing;
    private int ticks;
    private int startingWidth;
    private Vec3 drop = Vec3.ZERO;
    private final Map<String, Vec3> squadDrops = new LinkedHashMap<>();
    private List<Vec3> circleCenters = List.of();
    private WorldBorder border;
    private ServerBossEvent bossbar;
    private Difficulty previousDifficulty;
    private boolean previousNaturalRegeneration;
    private Boolean previousMobSpawning;
    private boolean matchRulesApplied;
    private boolean shrinkGlow;
    private Kill firstKill;
    private Kill longestKill;

    static ArenaMatch get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(ArenaMatch::load, ArenaMatch::new, "mcmap_match");
    }

    boolean isActive() {
        return active;
    }

    String redeploy(ServerLevel level, ServerPlayer player, Vec2 requested) {
        var participant = participants.get(player.getUUID());
        if (!active || ticks < 0 || participant == null || !participant.entered || participant.eliminated
                || participant.downed.active() || !player.isAlive() || player.isSpectator()) {
            return "round_redeploy_unavailable";
        }
        int seconds = ticks / 20;
        Vec3 center = circleCenterAt(circleCenters, seconds);
        double radius = circleWidth(startingWidth, seconds) / 2;
        EntityDimensions body = player.getDimensions(Pose.STANDING);
        Vec3 destination;
        if (requested != null) {
            if (Math.abs(requested.x - center.x) > radius || Math.abs(requested.y - center.z) > radius) {
                return "round_redeploy_outside";
            }
            destination = ArenaPositions.dropAbove(level, body, requested.x, requested.y);
        } else {
            var random = level.getRandom();
            destination = null;
            for (int attempt = 0; attempt < 8 && destination == null && radius > 0; attempt++) {
                double x = center.x + (random.nextDouble() * 2 - 1) * radius;
                double z = center.z + (random.nextDouble() * 2 - 1) * radius;
                destination = ArenaPositions.dropAbove(level, body, x, z);
            }
            if (destination == null) destination = ArenaPositions.dropAbove(level, body, center.x, center.z);
        }
        if (destination == null) return "round_redeploy_blocked";
        beginDescent(level, player, participant, destination);
        return null;
    }

    String voiceRoom(ServerPlayer player) {
        if (active && ticks >= 0) {
            var participant = participants.get(player.getUUID());
            if (participant == null) {
                return VOICE_LOBBY;
            }
            if (participant.eliminated || player.isSpectator()) {
                return VOICE_SPECTATORS;
            }
            return participant.team.isEmpty() ? VOICE_LOBBY : participant.team;
        }
        return VOICE_LOBBY;
    }

    boolean isTesting() {
        return active && testing;
    }

    boolean shrinkGlow() {
        return shrinkGlow;
    }

    void setShrinkGlow(boolean enabled) {
        shrinkGlow = enabled;
        setDirty();
    }

    boolean limitsWeapons(ServerPlayer player) {
        Participant participant = participants.get(player.getUUID());
        return active && ticks >= 0 && participant != null && !participant.eliminated;
    }

    boolean isDowned(ServerPlayer player) {
        var participant = participants.get(player.getUUID());
        return active && participant != null && !participant.eliminated && participant.downed.active();
    }

    boolean canOpenAirdrop(ServerPlayer player, BlockPos pos) {
        var participant = participants.get(player.getUUID());
        return active && airdrops.contains(pos) && participant != null
            && !participant.eliminated && !participant.downed.active();
    }

    void reconcileHealthOnLogin(ServerPlayer player) {
        var participant = participants.get(player.getUUID());
        if (!active || participant == null || participant.eliminated) {
            ArenaHealth.leave(player);
        }
    }

    void onDamage(LivingDamageEvent event, ServerPlayer player) {
        var participant = participants.get(player.getUUID());
        if (!active || ticks < 0 || participant == null || participant.eliminated || event.getAmount() <= 0) {
            return;
        }
        for (var member : participants.values()) {
            if (player.getUUID().equals(member.downed.rescuer)) {
                member.downed.resetRescue();
            }
        }
        var source = event.getSource();
        if (participant.downed.used || event.getAmount() < player.getHealth()
                || source.is(DamageTypes.GENERIC_KILL) || source.is(DamageTypes.FELL_OUT_OF_WORLD)
                || !hasStandingTeammate(player, participant)) {
            return;
        }
        UUID attacker = source.getEntity() instanceof ServerPlayer enemy ? enemy.getUUID() : null;
        double distance = source.getEntity() instanceof ServerPlayer enemy && enemy.serverLevel() == player.serverLevel()
            ? enemy.distanceTo(player) : 0;
        participant.downed.start(ticks, attacker, distance);
        event.setAmount(0);
        player.setHealth(1);
        ArenaDowned.applyPose(player);
        player.sendSystemMessage(ArenaMessages.component("round_downed", ArenaDowned.BLEED_TICKS / 20));
        setDirty();
    }

    boolean startRescue(ServerPlayer rescuer, Entity target) {
        if (!active || !(target instanceof ServerPlayer player) || !isDowned(player)) {
            return false;
        }
        var participant = participants.get(player.getUUID());
        var down = participant.downed;
        if (canRescue(rescuer, player, participant) && down.rescuer == null) {
            down.rescuer = rescuer.getUUID();
            rescuer.sendSystemMessage(ArenaMessages.component("round_rescue_start", player.getScoreboardName()));
        }
        return true;
    }

    private boolean hasStandingTeammate(ServerPlayer player, Participant participant) {
        var players = player.getServer().getPlayerList();
        return participants.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(player.getUUID())
            && entry.getValue().team.equals(participant.team) && isStanding(entry.getValue())
            && canStandWith(players.getPlayer(entry.getKey()), player));
    }

    private static boolean canStandWith(ServerPlayer teammate, ServerPlayer player) {
        return teammate != null && teammate.isAlive() && !teammate.isSpectator()
            && teammate.serverLevel() == player.serverLevel();
    }

    private static boolean isStanding(Participant participant) {
        return participant != null && !participant.eliminated && !participant.downed.active();
    }

    private boolean canRescue(ServerPlayer rescuer, ServerPlayer player, Participant target) {
        var helper = participants.get(rescuer.getUUID());
        return rescuer != player && isStanding(helper) && helper.team.equals(target.team)
            && rescuer.isAlive() && !rescuer.isSpectator() && rescuer.isShiftKeyDown()
            && rescuer.serverLevel() == player.serverLevel() && rescuer.hasLineOfSight(player)
            && rescuer.distanceToSqr(player) <= ArenaDowned.RESCUE_RANGE_SQUARED;
    }

    private void tickDowned(ServerPlayer player, Participant participant) {
        var down = participant.downed;
        if (ticks >= down.deadline || !hasStandingTeammate(player, participant)) {
            player.hurt(player.damageSources().genericKill(), Float.MAX_VALUE);
            return;
        }
        ArenaDowned.applyPose(player);
        if (down.rescuer != null) {
            var rescuer = player.getServer().getPlayerList().getPlayer(down.rescuer);
            if (rescuer == null || !canRescue(rescuer, player, participant)) {
                down.resetRescue();
            } else if (++down.rescueProgress >= ArenaDowned.RESCUE_TICKS) {
                down.recover(player);
                player.setHealth(Math.min(6, player.getMaxHealth()));
                player.sendSystemMessage(ArenaMessages.component("round_rescued", rescuer.getScoreboardName()));
                rescuer.sendSystemMessage(ArenaMessages.component("round_rescue_done", player.getScoreboardName()));
                setDirty();
                return;
            } else if (ticks % 20 == 0) {
                rescuer.displayClientMessage(ArenaMessages.component("round_rescue_progress",
                    (ArenaDowned.RESCUE_TICKS - down.rescueProgress + 19) / 20), true);
            }
        }
        if (ticks % 20 == 0) {
            player.displayClientMessage(ArenaMessages.component("round_bleedout", (down.deadline - ticks + 19) / 20), true);
        }
    }

    String start(ServerLevel level, ServerPlayer operator, boolean test) {
        if (active) {
            return testing ? ArenaMessages.text("round_already_testing") : ArenaMessages.text("round_already_active");
        }
        var arena = ArenaTerrain.get(level);
        var scoreboard = level.getScoreboard();
        var lobby = scoreboard.getObjective("mcb_lobby");
        if (arena.phaseCode() != 2 || arena.lootPhase() != 3 || lobby == null
                || !scoreboard.hasPlayerScore("#selected", lobby) || !scoreboard.hasPlayerScore("#prepared", lobby)
                || scoreboard.getOrCreatePlayerScore("#selected", lobby).getScore()
                    != scoreboard.getOrCreatePlayerScore("#prepared", lobby).getScore()) {
            return ArenaMessages.text("round_prepare_first");
        }
        if (test && (operator == null || !operator.isAlive())) {
            return ArenaMessages.text("round_test_require_player");
        }
        var roster = test ? List.of(operator) : level.getServer().getPlayerList().getPlayers().stream()
            .filter(ServerPlayer::isAlive)
            .filter(player -> player.getTeam() != null && TEAMS.contains(player.getTeam().getName()))
            .toList();
        if (!test && roster.stream().map(ServerPlayer::getTeam).distinct().count() < 2) {
            return ArenaMessages.text("round_teams_required");
        }

        ArenaTerrain.Bounds bounds = arena.bounds();
        WorldBorder worldBorder = level.getWorldBorder();
        var spawn = level.getLevelData();
        if (!worldBorder.isWithinBounds(new BlockPos(bounds.minX(), 0, bounds.minZ()))
                || !worldBorder.isWithinBounds(new BlockPos(bounds.maxX(), 0, bounds.maxZ()))
                || !worldBorder.isWithinBounds(new BlockPos(spawn.getXSpawn(), 0, spawn.getZSpawn()))) {
            return ArenaMessages.text("round_border_too_small");
        }
        float width = 0;
        float height = 0;
        for (ServerPlayer player : roster) {
            EntityDimensions body = player.getDimensions(Pose.STANDING);
            width = Math.max(width, body.width);
            height = Math.max(height, body.height);
        }
        var body = EntityDimensions.fixed(width, height);
        var plannedDrops = new LinkedHashMap<String, Vec3>();
        for (String squad : roster.stream().map(player -> test ? "" : player.getTeam().getName()).distinct().toList()) {
            Vec3 safeDrop = ArenaPositions.randomDrop(level, bounds, body, plannedDrops.values());
            if (safeDrop == null) {
                return ArenaMessages.text("round_drop_missing");
            }
            plannedDrops.put(squad, safeDrop);
        }
        squadDrops.clear();
        squadDrops.putAll(plannedDrops);
        drop = plannedDrops.values().iterator().next();
        startingWidth = Math.min(bounds.maxX() - bounds.minX() + 1, bounds.maxZ() - bounds.minZ() + 1);
        circleCenters = randomCircleCenters(bounds, startingWidth, level.getRandom());
        for (ServerPlayer player : roster) {
            pendingReturn.remove(player.getUUID());
            clearInventory(player);
            ArenaHealth.enter(player);
            player.setHealth(player.getMaxHealth());
            player.getFoodData().setFoodLevel(20);
            participants.put(player.getUUID(), new Participant(
                test ? "" : player.getTeam().getName(), player.getGameProfile().getName()));
        }
        clearRoundDrops(level, arena);
        airdrops.clear();
        firstKill = null;
        longestKill = null;
        testing = test;
        active = true;
        ticks = -COUNTDOWN;
        applyRules(level.getServer());
        setDirty();
        return null;
    }

    void tick(ServerLevel level) {
        if (!pendingReturn.isEmpty()) {
            var players = level.getServer().getPlayerList();
            for (ServerPlayer player : List.copyOf(players.getPlayers())) {
                if (pendingReturn.contains(player.getUUID()) && hasPlayConnection(player)) {
                    player = respawnIfNeeded(player);
                    if (!player.isAlive()) {
                        continue;
                    }
                    returnAfterMatch(level, player, ArenaMessages.text("round_over"));
                    pendingReturn.remove(player.getUUID());
                    setDirty();
                }
            }
        }
        if (!active) {
            return;
        }
        if (!matchRulesApplied) {
            applyRules(level.getServer());
        }
        initializeDisplay(level);
        if (ticks % 20 == 0) {
            updateDisplay();
            announceShrink(level);
            int seconds = ticks / 20;
            BlockPos landed = airdrops.release(level, ArenaTerrain.get(level), seconds, startingWidth,
                circleCenterAt(circleCenters, seconds + 120));
            if (landed != null) {
                for (UUID id : participants.keySet()) {
                    var player = level.getServer().getPlayerList().getPlayer(id);
                    if (player != null) {
                        player.sendSystemMessage(ArenaMessages.component("round_airdrop_landed",
                            landed.getX(), landed.getY(), landed.getZ()));
                    }
                }
            }
            setDirty();
        }
        Map<String, Integer> kills = killScores();
        var players = level.getServer().getPlayerList();
        for (var entry : participants.entrySet()) {
            var player = players.getPlayer(entry.getKey());
            var participant = entry.getValue();
            if (!hasPlayConnection(player)) {
                player = null;
            } else if (participant.eliminated) {
                player = respawnIfNeeded(player);
            }
            tickParticipant(level, player, participant, kills);
        }
        if (!testing && ticks >= 0) {
            Set<String> remainingTeams = participants.values().stream().filter(p -> !p.eliminated)
                .map(p -> p.team).collect(Collectors.toSet());
            if (remainingTeams.size() <= 1) {
                String winner = remainingTeams.stream().findFirst().map(ArenaMatch::teamName).orElse(null);
                finish(level, winner == null ? ArenaMessages.text("round_draw") : ArenaMessages.text("round_winner", winner), true);
                return;
            }
        }
        ticks++;
    }

    private static boolean hasPlayConnection(ServerPlayer player) {
        return player != null && player.connection != null && player.connection.player == player
            && player.connection.isAcceptingMessages();
    }

    private static ServerPlayer respawnIfNeeded(ServerPlayer player) {
        if (player.isDeadOrDying()) {
            var connection = player.connection;
            // The vanilla handler also replaces the connection's player reference used on logout.
            connection.handleClientCommand(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
            return connection.player;
        }
        return player;
    }

    void onDeath(ServerPlayer player, DamageSource source) {
        if (!active) {
            return;
        }
        Participant participant = participants.get(player.getUUID());
        if (participant == null || participant.eliminated) {
            return;
        }
        participant.airborne = false;
        participant.eliminated = true;
        UUID downer = participant.downed.attacker;
        double downDistance = participant.downed.distance;
        if (participant.downed.active()) {
            participant.downed.recover(player);
        }
        if (player.serverLevel().dimension() == ServerLevel.OVERWORLD) {
            participant.deathPosition = player.position();
        }
        boolean directKill = source.getEntity() instanceof ServerPlayer;
        UUID killerId = directKill ? source.getEntity().getUUID() : downer;
        if (ticks >= 0 && killerId != null && !killerId.equals(player.getUUID())) {
            double distance = downDistance;
            if (directKill) {
                var attacker = (ServerPlayer) source.getEntity();
                distance = attacker.serverLevel() == player.serverLevel() ? attacker.distanceTo(player) : 0;
            }
            recordKill(killerId, participant, distance);
        }
        setDirty();
    }

    private void recordKill(UUID killerId, Participant victim, double distance) {
        Participant killer = participants.get(killerId);
        if (killer == null || killer.team.equals(victim.team)) {
            return;
        }
        killer.kills++;
        var kill = new Kill(killer.name, victim.name, distance);
        if (firstKill == null) {
            firstKill = kill;
        }
        if (longestKill == null || distance > longestKill.distance()) {
            longestKill = kill;
        }
    }

    void finish(ServerLevel level, String message) {
        finish(level, message, false);
    }

    private void finish(ServerLevel level, String message, boolean completed) {
        active = false;
        testing = false;
        restoreRules(level.getServer());
        if (bossbar != null) {
            bossbar.removeAllPlayers();
        }
        bossbar = null;
        border = null;
        var players = level.getServer().getPlayerList();
        var summary = matchSummary(message);
        int highestKills = participants.values().stream().mapToInt(participant -> participant.kills).max().orElse(0);
        for (var entry : participants.entrySet()) {
            UUID id = entry.getKey();
            var participant = entry.getValue();
            ServerPlayer player = players.getPlayer(id);
            if (hasPlayConnection(player)) {
                sidebar.hide(player);
                if (participant.appliedGlow != null && player.getEffect(MobEffects.GLOWING) == participant.appliedGlow) {
                    player.removeEffect(MobEffects.GLOWING);
                }
            } else {
                player = null;
            }
            if (player != null && player.isAlive()) {
                returnAfterMatch(level, player, message);
                if (completed) {
                    showRoundHonors(player, participant, highestKills);
                }
            } else {
                pendingReturn.add(id);
            }
        }
        sidebar.clear();
        participants.clear();
        squadDrops.clear();
        circleCenters = List.of();
        airdrops.clear();
        firstKill = null;
        longestKill = null;
        setDirty();
        var arena = ArenaTerrain.get(level);
        clearRoundDrops(level, arena);
        arena.clearLoot(level);
        arena.requestReset();
        var functions = level.getServer().getFunctions();
        functions.get(STOP_LOOT).ifPresent(function -> functions.execute(function,
            functions.getGameLoopSender().withLevel(level)));
        players.broadcastSystemMessage(summary, false);
    }

    private void showRoundHonors(ServerPlayer player, Participant participant, int highestKills) {
        String name = player.getGameProfile().getName();
        if (highestKills > 0 && participant.kills == highestKills) {
            ArenaKillIcons.show(player, ArenaKillIcons.Honor.KILL_LEADER);
        }
        if (firstKill != null && firstKill.attacker().equals(name)) {
            ArenaKillIcons.show(player, ArenaKillIcons.Honor.FIRST_KILL);
        }
        if (longestKill != null && longestKill.attacker().equals(name)) {
            ArenaKillIcons.show(player, ArenaKillIcons.Honor.LONGEST_KILL);
        }
    }

    private void tickParticipant(ServerLevel level, ServerPlayer player, Participant participant, Map<String, Integer> kills) {
        if (participant.hudPlayer != player) {
            if (participant.hudPlayer != null) {
                bossbar.removePlayer(participant.hudPlayer);
            }
            participant.hudPlayer = player;
            if (player != null) {
                bossbar.addPlayer(player);
            }
        }
        if (player == null) {
            participant.borderSentTo = null;
            if (!testing && ticks >= 0 && !participant.eliminated) {
                boolean bledOut = participant.downed.active() && ticks >= participant.downed.deadline;
                if (++participant.offlineTicks >= DISCONNECT_GRACE || bledOut) {
                    participant.eliminated = true;
                    if (participant.downed.active()) {
                        recordKill(participant.downed.attacker, participant, participant.downed.distance);
                    }
                    setDirty();
                }
            }
            return;
        }
        participant.offlineTicks = 0;
        if (!player.isAlive()) {
            return;
        }
        if (participant.name.isEmpty()) {
            participant.name = player.getGameProfile().getName();
        }
        sidebar.show(player, kills);
        if (participant.eliminated) {
            spectate(level, player, participant);
            sendBorder(player, participant);
            return;
        }
        if (ticks % 10 == 0) {
            ArenaHealth.restoreHunger(player);
        }
        if (ticks < 0) {
            return;
        }
        ArenaHealth.enter(player);
        if (player.gameMode.getGameModeForPlayer() != GameType.ADVENTURE) {
            player.setGameMode(GameType.ADVENTURE);
        }
        boolean embeddedOnJoin = participant.entered && player.serverLevel() == level
            && participant.borderSentTo != player
            && level.getBlockCollisions(player, player.getBoundingBox()).iterator().hasNext();
        if (!participant.entered || player.serverLevel() != level || embeddedOnJoin) {
            var arena = ArenaTerrain.get(level);
            EntityDimensions body = player.getDimensions(Pose.STANDING);
            Vec3 squadDrop = squadDrops.getOrDefault(participant.team, drop);
            if (!arena.contains(BlockPos.containing(squadDrop)) || !ArenaPositions.isDropClear(level, squadDrop, body)) {
                if (ticks % 20 != 0) {
                    return;
                }
                Vec3 safeDrop = ArenaPositions.randomDrop(level, arena.bounds(), body, squadDrops.values());
                if (safeDrop == null) {
                    player.displayClientMessage(Component.literal(ArenaMessages.text("round_drop_blocked")), true);
                    return;
                }
                squadDrop = safeDrop;
                squadDrops.put(participant.team, safeDrop);
                setDirty();
            }
            if (!participant.entered) {
                clearInventory(player);
                player.setHealth(player.getMaxHealth());
            }
            beginDescent(level, player, participant, squadDrop);
        }
        ArenaWeapons.enforce(player);
        sendBorder(player, participant);
        if (participant.airborne) {
            if (player.onGround() || player.isInWaterOrBubble()) {
                participant.airborne = false;
                setDirty();
            } else if (!player.hasEffect(MobEffects.SLOW_FALLING)) {
                player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 40, 0, false, false));
            }
        }
        if (ticks % 20 == 0 && (border.getSize() <= 0 || border.getDistanceToBorder(player) < 0)) {
            player.hurt(level.damageSources().outOfBorder(), 1.0F);
        }
        if (player.isAlive() && participant.downed.active()) {
            tickDowned(player, participant);
        }
    }

    private void beginDescent(ServerLevel level, ServerPlayer player, Participant participant, Vec3 destination) {
        player.stopRiding();
        player.teleportTo(level, destination.x, destination.y, destination.z, player.getYRot(), 20);
        player.setOnGround(false);
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;
        player.fallDistance = 0;
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 40, 0, false, false));
        participant.entered = true;
        participant.airborne = true;
        participant.borderSentTo = null;
        setDirty();
    }

    private void sendBorder(ServerPlayer player, Participant participant) {
        if (participant.borderSentTo != player) {
            ArenaNetwork.sendZone(player, border);
            participant.borderSentTo = player;
        }
    }

    private void spectate(ServerLevel level, ServerPlayer player, Participant participant) {
        ArenaHealth.leave(player);
        if (!player.isSpectator()) {
            player.setGameMode(GameType.SPECTATOR);
            player.setCamera(player);
        }
        if (participant.deathPosition != null) {
            Vec3 pos = participant.deathPosition;
            player.teleportTo(level, pos.x, pos.y, pos.z, player.getYRot(), player.getXRot());
            participant.deathPosition = null;
            setDirty();
        }
    }

    private Map<String, Integer> killScores() {
        var scores = new LinkedHashMap<String, Integer>();
        for (Participant participant : participants.values()) {
            if (!participant.name.isEmpty()) {
                scores.put((participant.eliminated ? "§8× " : "§a● ") + participant.name, participant.kills);
            }
        }
        return scores;
    }

    Component aliveRoster() {
        if (!active) {
            return ArenaMessages.component("round_alive_idle");
        }
        var names = participants.values().stream().filter(participant -> !participant.eliminated)
            .map(participant -> participant.name).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        return ArenaMessages.component("round_alive_list", names.size(), String.join("、", names));
    }

    private Component matchSummary(String result) {
        String top = killScores().entrySet().stream()
            .filter(entry -> entry.getValue() > 0)
            .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder())
                .thenComparing(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER)))
            .limit(3)
            .map(entry -> ArenaMessages.text("round_kill_entry", entry.getKey(), entry.getValue()))
            .collect(Collectors.joining(" · "));
        int seconds = Math.max(0, ticks / 20);
        return Component.literal(ArenaMessages.text("round_summary", result,
            formattedTime(seconds), participants.size(), top.isEmpty() ? ArenaMessages.text("round_no_kills") : top,
            firstKill == null ? ArenaMessages.text("round_no_highlight")
                : ArenaMessages.text("round_first_kill", firstKill.attacker(), firstKill.victim()),
            longestKill == null ? ArenaMessages.text("round_no_highlight")
                : ArenaMessages.text("round_longest_kill", longestKill.attacker(), longestKill.victim(),
                    String.format(Locale.ROOT, "%.1f", longestKill.distance()))));
    }

    private static String formattedTime(int seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    static double circleWidth(int initial, int seconds) {
        double width = initial;
        for (int[] shrink : SHRINKS) {
            if (seconds < shrink[0]) {
                break;
            }
            int target = Math.min(initial, shrink[2]);
            double progress = Math.min(1, (seconds - shrink[0]) / (double) (shrink[1] - shrink[0]));
            width += (target - width) * progress;
            if (progress < 1) {
                break;
            }
        }
        return width;
    }

    static List<Vec3> randomCircleCenters(ArenaTerrain.Bounds bounds, int initialWidth, RandomSource random) {
        var centers = new ArrayList<Vec3>();
        var center = new Vec3(bounds.centerX(), 0, bounds.centerZ());
        centers.add(center);
        int width = initialWidth;
        for (int[] shrink : SHRINKS) {
            int target = Math.min(initialWidth, shrink[2]);
            double margin = (width - target) / 2.0;
            center = center.add((random.nextDouble() * 2 - 1) * margin, 0, (random.nextDouble() * 2 - 1) * margin);
            centers.add(center);
            width = target;
        }
        return List.copyOf(centers);
    }

    static Vec3 circleCenterAt(List<Vec3> centers, int seconds) {
        for (int i = 0; i < SHRINKS.length; i++) {
            int[] shrink = SHRINKS[i];
            if (seconds < shrink[1]) {
                double progress = Math.max(0, (seconds - shrink[0]) / (double) (shrink[1] - shrink[0]));
                return centers.get(i).lerp(centers.get(i + 1), progress);
            }
        }
        return centers.get(centers.size() - 1);
    }

    private void applyRules(MinecraftServer server) {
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
        for (String name : TEAMS) {
            var team = server.getScoreboard().getPlayerTeam(name);
            if (team != null) {
                previousNameTags.putIfAbsent(name, team.getNameTagVisibility());
                team.setNameTagVisibility(Team.Visibility.NEVER);
                team.setAllowFriendlyFire(true);
            }
        }
        matchRulesApplied = true;
        setDirty();
    }

    private void restoreRules(MinecraftServer server) {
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
        previousNameTags.clear();
        matchRulesApplied = false;
    }

    private void announceShrink(ServerLevel level) {
        if (ticks < 0) {
            return;
        }
        int seconds = ticks / 20;
        for (int i = 0; i < SHRINKS.length; i++) {
            int[] shrink = SHRINKS[i];
            boolean starting = seconds == shrink[0];
            if (!starting && seconds != shrink[0] - SHRINK_WARNING_SECONDS) {
                continue;
            }
            int target = Math.min(startingWidth, shrink[2]);
            Vec3 center = circleCenters.get(i + 1);
            var animation = new ClientboundSetTitlesAnimationPacket(5, 45, 10);
            var subtitle = new ClientboundSetSubtitleTextPacket(
                Component.literal(ArenaMessages.text("round_shrink_detail", i + 1, target, Math.round(center.x), Math.round(center.z))));
            var title = new ClientboundSetTitleTextPacket(Component.literal(starting ? ArenaMessages.text("round_shrink_start")
                : ArenaMessages.text("round_shrink_warning", SHRINK_WARNING_SECONDS)));
            var players = level.getServer().getPlayerList();
            for (var entry : participants.entrySet()) {
                ServerPlayer player = players.getPlayer(entry.getKey());
                if (!entry.getValue().eliminated && player != null && player.isAlive()) {
                    player.connection.send(animation);
                    player.connection.send(subtitle);
                    player.connection.send(title);
                    if (starting && shrinkGlow) {
                        var effect = new MobEffectInstance(MobEffects.GLOWING, SHRINK_GLOW_TICKS, 0, false, false);
                        if (!player.hasEffect(MobEffects.GLOWING)) {
                            entry.getValue().appliedGlow = effect;
                        }
                        player.addEffect(effect);
                    }
                }
            }
            return;
        }
    }

    private void initializeDisplay(ServerLevel level) {
        if (bossbar != null) {
            return;
        }
        bossbar = new ServerBossEvent(Component.literal(ArenaMessages.text("round_drop_title")), BossEvent.BossBarColor.YELLOW,
            BossEvent.BossBarOverlay.PROGRESS);
        border = new WorldBorder();
        var bounds = ArenaTerrain.get(level).bounds();
        if (circleCenters.size() != SHRINKS.length + 1) {
            circleCenters = Collections.nCopies(SHRINKS.length + 1, new Vec3(bounds.centerX(), 0, bounds.centerZ()));
        }
        var center = circleCenterAt(circleCenters, ticks / 20);
        border.setCenter(center.x, center.z);
        border.setSize(circleWidth(startingWidth, Math.max(0, ticks) / 20));
        updateDisplay();
    }

    private void updateDisplay() {
        String prefix = testing ? ArenaMessages.text("round_test_prefix") : "";
        long remaining = participants.values().stream().filter(participant -> !participant.eliminated).count();
        if (ticks < 0) {
            bossbar.setName(Component.literal(ArenaMessages.text("round_countdown", prefix, (-ticks + 19) / 20, remaining)));
            bossbar.setProgress(-ticks / (float) COUNTDOWN);
            return;
        }
        int seconds = ticks / 20;
        var center = circleCenterAt(circleCenters, seconds);
        double width = circleWidth(startingWidth, seconds);
        if (border.getCenterX() != center.x || border.getCenterZ() != center.z || border.getSize() != width) {
            border.setCenter(center.x, center.z);
            border.setSize(width);
            for (Participant participant : participants.values()) {
                if (hasPlayConnection(participant.borderSentTo)) {
                    ArenaNetwork.sendZone(participant.borderSentTo, border);
                }
            }
        }
        bossbar.setName(Component.literal(ArenaMessages.text("round_bossbar", prefix, formattedTime(seconds), Math.round(width), remaining)));
        bossbar.setProgress((float) (width / startingWidth));
    }

    private static void sendToLobby(ServerLevel level, ServerPlayer player) {
        player.setCamera(player);
        var worldData = level.getLevelData();
        var spawn = new BlockPos(worldData.getXSpawn(), worldData.getYSpawn(), worldData.getZSpawn());
        EntityDimensions body = player.getDimensions(Pose.STANDING);
        Vec3 destination = ArenaPositions.findLobbyFloor(level, spawn, body);
        if (destination == null) {
            destination = ArenaPositions.findLobbyFloor(level, BlockPos.containing(LOBBY_SIGN), body);
        }
        player.setGameMode(GameType.ADVENTURE);
        if (destination != null) {
            player.teleportTo(level, destination.x, destination.y, destination.z, worldData.getSpawnAngle(), 0);
            player.setDeltaMovement(Vec3.ZERO);
            player.hurtMarked = true;
            player.fallDistance = 0;
        } else {
            player.sendSystemMessage(Component.literal(ArenaMessages.text("round_lobby_spawn_missing")));
        }
        ArenaNetwork.sendZone(player, null);
    }

    private static void clearInventory(ServerPlayer player) {
        var inventory = player.getInventory();
        inventory.clearContent();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        // Closing a crafting menu returns its inputs, so clear again after closing.
        player.closeContainer();
        inventory.clearContent();
        player.inventoryMenu.broadcastChanges();
    }

    private static void clearRoundDrops(ServerLevel level, ArenaTerrain arena) {
        if (arena.isOpen()) {
            ArenaRoundDrops.get(level).clear(level, arena.bounds(), LOBBY_START_SIGN, LOBBY_RADIUS);
        }
    }

    private static void returnAfterMatch(ServerLevel level, ServerPlayer player, String result) {
        ArenaDowned.clearPose(player);
        clearInventory(player);
        ArenaHealth.leave(player);
        sendToLobby(level, player);
        player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
        player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(result)));
        player.connection.send(new ClientboundSetTitleTextPacket(Component.literal(ArenaMessages.text("round_result_title"))));
        player.playNotifySound(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.MASTER, 0.65f, 1.0f);
    }

    private static String teamName(String team) {
        return switch (team) {
            case "mcb_red" -> ArenaMessages.text("team_red");
            case "mcb_yellow" -> ArenaMessages.text("team_yellow");
            case "mcb_blue" -> ArenaMessages.text("team_blue");
            default -> ArenaMessages.text("team_green");
        };
    }

    @Override
    public CompoundTag save(CompoundTag root) {
        root.putBoolean("Active", active);
        root.putBoolean("Test", testing);
        root.putBoolean("ShrinkGlow", shrinkGlow);
        root.putInt("Ticks", ticks);
        root.putInt("Width", startingWidth);
        root.putLongArray("Airdrops", airdrops.save());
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
        root.putDouble("DropX", drop.x);
        root.putDouble("DropY", drop.y);
        root.putDouble("DropZ", drop.z);
        var drops = new CompoundTag();
        squadDrops.forEach((team, point) -> drops.put(team, savePosition(point)));
        root.put("SquadDrops", drops);
        var centers = new ListTag();
        circleCenters.forEach(center -> centers.add(savePosition(center)));
        root.put("CircleCenters", centers);
        if (firstKill != null) {
            root.put("FirstKill", firstKill.save());
        }
        if (longestKill != null) {
            root.put("LongestKill", longestKill.save());
        }
        ListTag players = new ListTag();
        participants.forEach((id, participant) -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("Player", id);
            row.putString("Team", participant.team);
            row.putString("Name", participant.name);
            row.putInt("Kills", participant.kills);
            row.putBoolean("Eliminated", participant.eliminated);
            row.putBoolean("Entered", participant.entered);
            row.putBoolean("Airborne", participant.airborne);
            row.putInt("Offline", participant.offlineTicks);
            participant.downed.save(row);
            if (participant.deathPosition != null) {
                row.putDouble("DeathX", participant.deathPosition.x);
                row.putDouble("DeathY", participant.deathPosition.y);
                row.putDouble("DeathZ", participant.deathPosition.z);
            }
            players.add(row);
        });
        root.put("Players", players);
        ListTag returning = new ListTag();
        pendingReturn.forEach(id -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("Player", id);
            returning.add(row);
        });
        root.put("PendingReturn", returning);
        return root;
    }

    private static ArenaMatch load(CompoundTag root) {
        ArenaMatch match = new ArenaMatch();
        match.active = root.getBoolean("Active");
        match.testing = root.getBoolean("Test");
        match.shrinkGlow = root.getBoolean("ShrinkGlow");
        match.ticks = root.getInt("Ticks");
        match.startingWidth = root.getInt("Width");
        match.airdrops.load(root.getLongArray("Airdrops"));
        if (root.contains("PreviousDifficulty", Tag.TAG_INT)) {
            match.previousDifficulty = Difficulty.byId(root.getInt("PreviousDifficulty"));
            match.previousNaturalRegeneration = root.getBoolean("PreviousNaturalRegeneration");
        }
        if (root.contains("PreviousMobSpawning", Tag.TAG_BYTE)) {
            match.previousMobSpawning = root.getBoolean("PreviousMobSpawning");
        }
        var nameTags = root.getCompound("PreviousNameTags");
        for (String name : TEAMS) {
            for (var visibility : Team.Visibility.values()) {
                if (nameTags.getString(name).equals(visibility.name())) {
                    match.previousNameTags.put(name, visibility);
                }
            }
        }
        match.drop = new Vec3(root.getDouble("DropX"), root.getDouble("DropY"), root.getDouble("DropZ"));
        var drops = root.getCompound("SquadDrops");
        drops.getAllKeys().forEach(team -> match.squadDrops.put(team, loadPosition(drops.getCompound(team))));
        match.circleCenters = root.getList("CircleCenters", Tag.TAG_COMPOUND).stream()
            .map(tag -> loadPosition((CompoundTag) tag)).toList();
        if (root.contains("FirstKill", Tag.TAG_COMPOUND)) {
            match.firstKill = Kill.load(root.getCompound("FirstKill"));
        }
        if (root.contains("LongestKill", Tag.TAG_COMPOUND)) {
            match.longestKill = Kill.load(root.getCompound("LongestKill"));
        }
        for (Tag entry : root.getList("Players", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            var participant = new Participant(row.getString("Team"), row.getString("Name"));
            participant.kills = row.getInt("Kills");
            participant.eliminated = row.getBoolean("Eliminated");
            participant.entered = row.getBoolean("Entered");
            participant.airborne = row.getBoolean("Airborne");
            participant.offlineTicks = row.getInt("Offline");
            participant.downed.load(row);
            if (row.contains("DeathY", Tag.TAG_DOUBLE)) {
                participant.deathPosition = new Vec3(row.getDouble("DeathX"), row.getDouble("DeathY"), row.getDouble("DeathZ"));
            }
            match.participants.put(row.getUUID("Player"), participant);
        }
        for (Tag entry : root.getList("PendingReturn", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) entry;
            match.pendingReturn.add(row.getUUID("Player"));
        }
        return match;
    }

    private static CompoundTag savePosition(Vec3 position) {
        var tag = new CompoundTag();
        tag.putDouble("X", position.x);
        tag.putDouble("Y", position.y);
        tag.putDouble("Z", position.z);
        return tag;
    }

    private static Vec3 loadPosition(CompoundTag tag) {
        return new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"));
    }
}
