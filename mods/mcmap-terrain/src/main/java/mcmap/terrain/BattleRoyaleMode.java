package mcmap.terrain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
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
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import static mcmap.terrain.BattleRoyaleZone.SHRINKS;
import static mcmap.terrain.BattleRoyaleZone.circleCenterAt;
import static mcmap.terrain.BattleRoyaleZone.circleWidth;
import static mcmap.terrain.BattleRoyaleZone.randomCircleCenters;
import static mcmap.terrain.GameSession.formattedTime;
import static mcmap.terrain.PlayerManager.clearInventory;
import static mcmap.terrain.PlayerManager.hasPlayConnection;
import static mcmap.terrain.PlayerManager.respawnIfNeeded;

/** Battle royale policy and its per-round state. No static world or player references. */
final class BattleRoyaleMode implements MatchMode {
    private static final int SHRINK_WARNING_SECONDS = 10;
    private static final int SHRINK_GLOW_TICKS = 200;
    private final GameSession session;
    private final Map<UUID, Participant> participants;
    private final ArenaScoreboard sidebar;
    private final ArenaAirdrops airdrops = new ArenaAirdrops();
    private int startingWidth;
    private Vec3 drop = Vec3.ZERO;
    private final Map<String, Vec3> squadDrops = new LinkedHashMap<>();
    private List<Vec3> circleCenters = List.of();
    private WorldBorder border;
    private ServerBossEvent bossbar;

    BattleRoyaleMode(GameSession session) {
        this.session = session;
        sidebar = new ArenaScoreboard(session);
        this.participants = session.participants;
    }

    @Override
    public String prepare(ServerLevel level, List<ServerPlayer> roster) {
        boolean test = session.testing;
        int minimum = session.config.minimumTeams();
        if (!test && participants.values().stream().map(p -> p.team).distinct().count() < minimum) {
            return minimum == 2 ? ArenaMessages.text("round_teams_required")
                : ArenaMessages.text("core_minimum_teams", minimum);
        }
        var arena = ArenaTerrain.get(level);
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
        var map = arena.maps.active();
        var columns = new java.util.ArrayList<MapDefinition.Point>();
        if (map != null) columns.addAll(map.spawns());
        for (String squad : participants.values().stream().map(p -> p.team).distinct().toList()) {
            Vec3 safeDrop = null;
            while (safeDrop == null && !columns.isEmpty()) {
                var column = map.absolute(columns.remove(level.getRandom().nextInt(columns.size())));
                safeDrop = ArenaPositions.dropAbove(level, body, column.getX() + 0.5, column.getZ() + 0.5);
            }
            if (safeDrop == null) safeDrop = ArenaPositions.randomDrop(level, bounds, body, plannedDrops.values());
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
        if (map!=null && map.format()==2 && !map.markers().isEmpty()) {
            circleCenters = BattleRoyaleZone.groundFinal(circleCenters,map,startingWidth);
        }
        return null;
    }

    @Override
    public void tick(ServerLevel level) {
        initializeDisplay(level);
        if (session.ticks % 20 == 0) {
            updateDisplay();
            announceShrink(level);
            int seconds = session.ticks / 20;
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
        }
        Map<String, Integer> kills = session.ticks % 10 == 0 ? session.killScores() : null;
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
    }

    @Override
    public Result result() {
        String winner = "";
        for (var p : participants.values()) {
            if (p.eliminated) continue;
            if (!winner.isEmpty() && !winner.equals(p.team)) return null;
            winner = p.team;
        }
        return new Result(winner.isEmpty() ? ArenaMessages.text("round_draw")
            : ArenaMessages.text("round_winner", TeamManager.name(winner)), winner);
    }

    @Override
    public void close() {
        if (bossbar != null) bossbar.removeAllPlayers();
        for (var p : participants.values()) {
            if (hasPlayConnection(p.hudPlayer)) sidebar.hide(p.hudPlayer);
            if (p.appliedGlow != null && hasPlayConnection(p.hudPlayer)
                    && p.hudPlayer.getEffect(MobEffects.GLOWING) == p.appliedGlow) {
                p.hudPlayer.removeEffect(MobEffects.GLOWING);
            }
        }
        sidebar.clear();
    }

    private static Vec3 streetDrop(ServerLevel level, EntityDimensions body, double x, double z) {
        var map = ArenaTerrain.get(level).maps.active();
        if (map!=null && map.format()==2 && level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING,
                (int)Math.floor(x),(int)Math.floor(z))>map.origin().y()+16) return null;
        return ArenaPositions.dropAbove(level,body,x,z);
    }

    @Override
    public String redeploy(ServerLevel level, ServerPlayer player, Vec2 requested) {
        var participant = participants.get(player.getUUID());
        if (session.ticks < 0 || participant == null || !participant.entered || participant.eliminated
                || participant.downed.active() || !player.isAlive() || player.isSpectator()) {
            return "round_redeploy_unavailable";
        }
        int seconds = session.ticks / 20;
        Vec3 center = circleCenterAt(circleCenters, seconds);
        double radius = circleWidth(startingWidth, seconds) / 2;
        EntityDimensions body = player.getDimensions(Pose.STANDING);
        Vec3 destination;
        if (requested != null) {
            if (Math.abs(requested.x - center.x) > radius || Math.abs(requested.y - center.z) > radius) {
                return "round_redeploy_outside";
            }
            destination = streetDrop(level,body,requested.x,requested.y);
        } else {
            var random = level.getRandom();
            destination = null;
            for (int attempt = 0; attempt < 8 && destination == null && radius > 0; attempt++) {
                double x = center.x + (random.nextDouble() * 2 - 1) * radius;
                double z = center.z + (random.nextDouble() * 2 - 1) * radius;
                destination = streetDrop(level,body,x,z);
            }
            if (destination == null) destination = streetDrop(level,body,center.x,center.z);
        }
        if (destination == null) return "round_redeploy_blocked";
        beginDescent(level, player, participant, destination);
        return null;
    }

    @Override
    public boolean limitsWeapons(ServerPlayer player) {
        Participant participant = participants.get(player.getUUID());
        return session.ticks >= 0 && participant != null && !participant.eliminated;
    }

    @Override
    public boolean canOpenAirdrop(ServerPlayer player, BlockPos pos) {
        var participant = participants.get(player.getUUID());
        return airdrops.contains(pos) && participant != null
            && !participant.eliminated && !participant.downed.active();
    }

    @Override
    public void onDamage(LivingDamageEvent event, ServerPlayer player) {
        var participant = participants.get(player.getUUID());
        if (session.ticks < 0 || participant == null || participant.eliminated || event.getAmount() <= 0) {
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
        participant.downed.start(session.ticks, attacker, distance);
        event.setAmount(0);
        player.setHealth(1);
        ArenaDowned.applyPose(player);
        player.sendSystemMessage(ArenaMessages.component("round_downed", ArenaDowned.BLEED_TICKS / 20));
        session.changed();
    }

    @Override
    public boolean startRescue(ServerPlayer rescuer, Entity target) {
        if (!(target instanceof ServerPlayer player) || !session.isDowned(player)) {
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
        if (session.ticks >= down.deadline || !hasStandingTeammate(player, participant)) {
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
                session.changed();
                return;
            } else if (session.ticks % 20 == 0) {
                rescuer.displayClientMessage(ArenaMessages.component("round_rescue_progress",
                    (ArenaDowned.RESCUE_TICKS - down.rescueProgress + 19) / 20), true);
            }
        }
        if (session.ticks % 20 == 0) {
            player.displayClientMessage(ArenaMessages.component("round_bleedout", (down.deadline - session.ticks + 19) / 20), true);
        }
    }

    @Override
    public void onDeath(ServerPlayer player, DamageSource source) {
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
        if (session.ticks >= 0 && killerId != null && !killerId.equals(player.getUUID())) {
            double distance = downDistance;
            if (directKill) {
                var attacker = (ServerPlayer) source.getEntity();
                distance = attacker.serverLevel() == player.serverLevel() ? attacker.distanceTo(player) : 0;
            }
            session.recordKill(killerId, participant, distance);
        }
        session.changed();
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
            if (!session.testing && session.ticks >= 0 && !participant.eliminated) {
                boolean bledOut = participant.downed.active() && session.ticks >= participant.downed.deadline;
                if (++participant.offlineTicks >= session.config.disconnectGraceTicks() || bledOut) {
                    participant.eliminated = true;
                    if (participant.downed.active()) {
                        session.recordKill(participant.downed.attacker, participant, participant.downed.distance);
                    }
                    session.changed();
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
        if (kills != null) sidebar.show(player, kills);
        if (participant.eliminated) {
            spectate(level, player, participant);
            sendBorder(player, participant);
            return;
        }
        if (session.ticks % 10 == 0) {
            ArenaHealth.restoreHunger(player);
        }
        if (session.ticks < 0) {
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
                if (session.ticks % 20 != 0) {
                    return;
                }
                Vec3 safeDrop = ArenaPositions.randomDrop(level, arena.bounds(), body, squadDrops.values());
                if (safeDrop == null) {
                    player.displayClientMessage(Component.literal(ArenaMessages.text("round_drop_blocked")), true);
                    return;
                }
                squadDrop = safeDrop;
                squadDrops.put(participant.team, safeDrop);
                session.changed();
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
                session.changed();
            } else if (!player.hasEffect(MobEffects.SLOW_FALLING)) {
                player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 40, 0, false, false));
            }
        }
        if (session.ticks % 20 == 0 && (border.getSize() <= 0 || border.getDistanceToBorder(player) < 0)) {
            player.hurt(level.damageSources().outOfBorder(), 1.0F);
        }
        if (player.isAlive() && participant.downed.active()) {
            tickDowned(player, participant);
        }
    }

    private void beginDescent(ServerLevel level, ServerPlayer player, Participant participant, Vec3 destination) {
        player.stopRiding();
        var arena = ArenaTerrain.get(level);
        var bounds = arena.bounds();
        boolean faceCenter = !participant.entered && arena.maps.active() != null;
        float yaw = faceCenter ? (float)Math.toDegrees(Math.atan2(destination.x - bounds.centerX(),
                bounds.centerZ() - destination.z)) : player.getYRot();
        player.teleportTo(level, destination.x, destination.y, destination.z, yaw, faceCenter ? 38 : 20);
        player.setOnGround(false);
        player.setDeltaMovement(Vec3.ZERO);
        player.hurtMarked = true;
        player.fallDistance = 0;
        player.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 40, 0, false, false));
        participant.entered = true;
        participant.airborne = true;
        participant.borderSentTo = null;
        session.changed();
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
            session.changed();
        }
    }

    private void announceShrink(ServerLevel level) {
        if (session.ticks < 0) {
            return;
        }
        int seconds = session.ticks / 20;
        for (int i = 0; i < SHRINKS.length; i++) {
            int[] shrink = SHRINKS[i];
            boolean starting = seconds == shrink[0];
            if (!starting && seconds != shrink[0] - SHRINK_WARNING_SECONDS) {
                continue;
            }
            long target = Math.round(BattleRoyaleZone.targetWidth(startingWidth, shrink));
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
                    if (starting && session.shrinkGlow) {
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
        var center = circleCenterAt(circleCenters, session.ticks / 20);
        border.setCenter(center.x, center.z);
        border.setSize(circleWidth(startingWidth, Math.max(0, session.ticks) / 20));
        updateDisplay();
    }

    private void updateDisplay() {
        String prefix = session.testing ? ArenaMessages.text("round_test_prefix") : "";
        long remaining = participants.values().stream().filter(participant -> !participant.eliminated).count();
        if (session.ticks < 0) {
            bossbar.setName(Component.literal(ArenaMessages.text("round_countdown", prefix, (-session.ticks + 19) / 20, remaining)));
            bossbar.setProgress(-session.ticks / (float) session.config.countdownTicks());
            return;
        }
        int seconds = session.ticks / 20;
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

    @Override
    public void save(CompoundTag root) {
        root.putInt("Width", startingWidth);
        root.putLongArray("Airdrops", airdrops.save());
        root.putDouble("DropX", drop.x);
        root.putDouble("DropY", drop.y);
        root.putDouble("DropZ", drop.z);
        var drops = new CompoundTag();
        squadDrops.forEach((team, point) -> drops.put(team, savePosition(point)));
        root.put("SquadDrops", drops);
        var centers = new ListTag();
        circleCenters.forEach(center -> centers.add(savePosition(center)));
        root.put("CircleCenters", centers);
    }

    @Override
    public void load(CompoundTag root) {
        startingWidth = root.getInt("Width");
        airdrops.load(root.getLongArray("Airdrops"));
        drop = new Vec3(root.getDouble("DropX"), root.getDouble("DropY"), root.getDouble("DropZ"));
        var drops = root.getCompound("SquadDrops");
        drops.getAllKeys().forEach(team -> squadDrops.put(team, loadPosition(drops.getCompound(team))));
        circleCenters = root.getList("CircleCenters", Tag.TAG_COMPOUND).stream()
            .map(tag -> loadPosition((CompoundTag) tag)).toList();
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
