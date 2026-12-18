package mcmap.terrain;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.Vec2Argument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLCommonSetupEvent;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

@Mod("mcmap_terrain")
public final class TerrainMod {
    static final Logger LOGGER = LogUtils.getLogger();
    private boolean lobbySignsPending;
    private ArenaBroadcast broadcast;

    public TerrainMod() {
        MinecraftForge.EVENT_BUS.register(this);
        FMLJavaModLoadingContext.get().getModEventBus().addListener(TerrainMod::setup);
    }

    private static void setup(FMLCommonSetupEvent event) {
        ArenaNetwork.register();
        event.enqueueWork(() -> ArenaMessages.load());
        ArenaKillIcons.setup(event);
        event.enqueueWork(TaczDownedFire::register);
    }

    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        if (event.getServer().isDedicatedServer()) broadcast = ArenaBroadcast.open();
        ArenaMessages.load();
        ArenaMessages.sync(event.getServer());
        lobbySignsPending = true;
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        for (var level : event.getServer().getAllLevels()) ArenaTerrain.get(level).maps.release();
        if (!event.getServer().isDedicatedServer()) MatchManager.get(event.getServer().overworld()).room.close();
        if (broadcast != null) broadcast.close();
        broadcast = null;
    }

    @SubscribeEvent
    public void loadItemSettings(AddReloadListenerEvent event) {
        ArenaItemConfig.load();
    }

    @SubscribeEvent
    public void refreshLootSettings(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) {
            var level = event.getPlayerList().getServer().overworld();
            if (level != null) ArenaLoot.get(level).refreshGunPack();
        }
    }

    @SubscribeEvent
    public void registerCommands(RegisterCommandsEvent event) {
        var loot = Commands.literal("loot").requires(source -> source.hasPermission(2))
            .then(Commands.literal("scan").executes(context -> scanLoot(context.getSource())))
            .then(Commands.literal("rate").executes(context -> showLootRate(context.getSource()))
                .then(Commands.argument("indoor", DoubleArgumentType.doubleArg(0, 100))
                    .executes(context -> {
                        double rate = DoubleArgumentType.getDouble(context, "indoor");
                        return setLootRate(context.getSource(), rate, rate);
                    })
                    .then(Commands.argument("outdoor", DoubleArgumentType.doubleArg(0, 100))
                        .executes(context -> setLootRate(context.getSource(),
                            DoubleArgumentType.getDouble(context, "indoor"), DoubleArgumentType.getDouble(context, "outdoor"))))))
            .then(Commands.literal("phase").executes(context ->
                ArenaTerrain.get(context.getSource().getLevel()).lootPhase()));
        LootCommands.addTo(loot);
        var begin = Commands.literal("begin")
            .executes(context -> beginAtBorder(context.getSource()))
            .then(Commands.argument("x1", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                .then(Commands.argument("z1", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                    .then(Commands.argument("x2", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                        .then(Commands.argument("z2", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                            .executes(TerrainMod::beginAtCoordinates)))));
        event.getDispatcher().register(Commands.literal("mcmap")
            .then(MapCommands.commands())
            .then(PlayerRooms.commands())
            .then(Commands.literal("rating")
                .executes(ctx -> rating(ctx.getSource(), false, false))
                .then(Commands.literal("top").executes(ctx -> rating(ctx.getSource(), true, false)))
                .then(Commands.literal("previous").executes(ctx -> rating(ctx.getSource(), false, true))
                    .then(Commands.literal("top").executes(ctx -> rating(ctx.getSource(), true, true)))))
            .then(Commands.literal("mode").requires(source -> source.hasPermission(2))
                .then(modeChoice(ModeRegistry.BATTLE_ROYALE))
                .then(modeChoice(ModeRegistry.DEATHMATCH))
                .then(modeChoice(ModeRegistry.DEMOLITION)))
            .then(Commands.literal("core").requires(source -> source.hasPermission(2))
                .then(Commands.literal("status").executes(context -> {
                    var source = context.getSource();
                    var level = source.getServer().overworld();
                    source.sendSuccess(() -> Component.literal(MatchManager.get(level).status(level)), false);
                    return 1;
                }))
                .then(Commands.literal("reload").executes(context -> {
                    var source = context.getSource();
                    if (!MatchManager.get(source.getServer().overworld()).reload(CoreConfig.path())) {
                        return reportFailure(source, ArenaMessages.text("core_invalid"));
                    }
                    source.sendSuccess(() -> ArenaMessages.component("core_reloaded"), false);
                    return 1;
                })))
            .then(Commands.literal("redeploy")
                .executes(context -> redeploy(context.getSource(), null))
                .then(Commands.argument("position", Vec2Argument.vec2(false))
                    .executes(context -> redeploy(context.getSource(), Vec2Argument.getVec2(context, "position")))))
            .then(Commands.literal("alive").executes(context -> {
                var source = context.getSource();
                source.sendSuccess(() -> MatchManager.get(source.getServer().overworld()).aliveRoster(), false);
                return 1;
            }))
            .then(Commands.literal("terrain")
                .requires(source -> source.hasPermission(2))
                .then(begin)
                .then(Commands.literal("reset").executes(context -> reset(context.getSource())))
                .then(Commands.literal("phase").executes(context ->
                    ArenaTerrain.get(context.getSource().getLevel()).phaseCode()))
                .then(Commands.literal("status").executes(context -> {
                    CommandSourceStack source = context.getSource();
                    String status = ArenaTerrain.get(source.getLevel()).status();
                    source.sendSuccess(() -> Component.literal(status), false);
                    return 1;
                })))
            .then(loot)
            .then(Commands.literal("messages").requires(source -> source.hasPermission(2))
                .then(Commands.literal("reload").executes(context -> reloadMessages(context.getSource())))
                .then(Commands.literal("sync").executes(context -> {
                    ArenaMessages.sync(context.getSource().getServer());
                    return 1;
                }))
                .then(Commands.literal("point_tool").executes(context ->
                    ArenaMessages.givePointTool(context.getSource().getPlayerOrException()))))
            .then(Commands.literal("round").requires(source -> source.hasPermission(2))
                .then(Commands.literal("phase").executes(context ->
                    MatchManager.get(context.getSource().getServer().overworld()).isActive() ? 1 : 0))
                .then(Commands.literal("start").executes(context -> startMatch(context.getSource(), false)))
                .then(Commands.literal("test_start").executes(context -> startMatch(context.getSource(), true)))
                .then(Commands.literal("shrink_glow").executes(context -> shrinkGlow(context.getSource(), null))
                    .then(Commands.argument("enabled", BoolArgumentType.bool()).executes(context ->
                        shrinkGlow(context.getSource(), BoolArgumentType.getBool(context, "enabled")))))
                .then(Commands.literal("test_end").executes(context -> finishMatch(context.getSource(), true))))
            .then(Commands.literal("forceend").requires(source -> source.hasPermission(2))
                .executes(context -> finishMatch(context.getSource(), false))));
    }

    private static int redeploy(CommandSourceStack source, net.minecraft.world.phys.Vec2 position)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var player = source.getPlayerOrException();
        var level = source.getServer().overworld();
        String error = MatchManager.get(level).redeploy(level, player, position);
        if (error != null) return reportFailure(source, ArenaMessages.text(error));
        source.sendSuccess(() -> ArenaMessages.component("round_redeploy_done"), false);
        return 1;
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            for (ServerLevel level : event.getServer().getAllLevels()) {
                ArenaTerrain.get(level).tick(level);
            }
            ServerLevel overworld = event.getServer().overworld();
            if (lobbySignsPending && overworld.hasChunkAt(ArenaLobby.START_SIGN)) {
                ArenaMessages.refreshSigns(event.getServer());
                lobbySignsPending = false;
            }
            var match = MatchManager.get(overworld);
            match.tick(overworld);
            if (broadcast != null && event.getServer().getTickCount() % 10 == 0) {
                broadcast.offer(match.broadcast(overworld));
            }
            if (event.getServer().getTickCount() % 20 == 0 && overworld.getScoreboard().getObjective("mcb_lobby") != null) {
                for (ServerPlayer player : overworld.players()) {
                    var jump = player.getEffect(MobEffects.JUMP);
                    if (player.isAlive() && !player.isSpectator()
                            && (jump == null || (jump.getAmplifier() == 0 && jump.getDuration() <= 40))) {
                        player.addEffect(new MobEffectInstance(MobEffects.JUMP, 80, 0, false, false, false));
                    }
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void trackLootEntity(EntityJoinLevelEvent event) {
        Entity entity = event.getEntity();
        var tags = entity.getTags();
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if ((tags.contains("mcb_auto") || tags.contains("mcb_auto_point")
                || tags.contains("mcb_loot") || tags.contains("mcb_pickup"))
                && !ArenaTerrain.get(level).prepareLootEntity(entity)) {
            event.setCanceled(true);
        } else if (entity instanceof Display.ItemDisplay display && tags.contains("mcb_extra") && !display.hasCustomName()) {
            display.setCustomName(Component.literal(GroundLootDisplay.EXTRA_MARKER));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void trackRoundDrops(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof ItemEntity item && event.getLevel() instanceof ServerLevel level
                && level.dimension() == ServerLevel.OVERWORLD
                && !ArenaRoundDrops.get(level).allowJoin(item, event.loadedFromDisk())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            MatchManager.get(player.getServer().overworld()).onDeath(player, event.getSource());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerDamage(LivingDamageEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer attacker
                && isDowned(attacker) && !event.getSource().is(DamageTypeTags.IS_EXPLOSION)) {
            event.setCanceled(true);
        } else if (event.getEntity() instanceof ServerPlayer player) {
            MatchManager.get(player.getServer().overworld()).onDamage(event, player);
        }
    }

    @SubscribeEvent
    public void restorePlayerHealthOnLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var manager = MatchManager.get(player.getServer().overworld());
            if (!player.getServer().isDedicatedServer()) manager.room.check(player);
            manager.reconcileHealthOnLogin(player);
        }
    }

    static boolean isDowned(ServerPlayer player) {
        return MatchManager.get(player.getServer().overworld()).isDowned(player);
    }

    @SubscribeEvent
    public void blockDownedAttack(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && isDowned(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void blockDownedInteraction(PlayerInteractEvent event) {
        if (event.isCancelable() && event.getEntity() instanceof ServerPlayer player && isDowned(player)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void preventArenaMobSpawn(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof Mob mob && !event.loadedFromDisk()
                && event.getLevel() instanceof ServerLevel level
                && ArenaTerrain.get(level).contains(mob.blockPosition())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void protectWheat(BlockEvent.FarmlandTrampleEvent event) {
        if (event.getEntity() instanceof ServerPlayer && event.getLevel() instanceof ServerLevel level
                && ArenaTerrain.get(level).contains(event.getPos())
                && level.getBlockState(event.getPos().above()).is(Blocks.WHEAT)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void limitDroppedWeapons(EntityItemPickupEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            var match = MatchManager.get(player.getServer().overworld());
            if (match.isDowned(player) || (match.limitsWeapons(player) && !ArenaWeapons.canCarry(player, event.getItem().getItem()))) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void blockContainerUse(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        if (level.dimension() == ServerLevel.OVERWORLD && MatchManager.get(level).canOpenAirdrop(player, event.getPos())) {
            return;
        }
        ArenaTerrain arena = ArenaTerrain.get(level);
        if ((arena.maps.locks(event.getPos()) || arena.contains(event.getPos()) || arena.contains(player.blockPosition()))
                && isContainer(level, event.getPos())) {
            var block = level.getBlockState(event.getPos());
            if ((block.is(Blocks.CHEST) || block.is(Blocks.TRAPPED_CHEST)) && !player.isSpectator() && !isDowned(player)
                    && level.getBlockEntity(event.getPos()) instanceof ChestBlockEntity chest
                    && ArenaChestLoot.prepare(level, arena, chest)) {
                return;
            }
            cancelUse(event, player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void blockEntityUse(PlayerInteractEvent.EntityInteract event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof Interaction click
                && click.getTags().contains("mcb_pickup")) {
            LootPickup.takeClicked(player, click);
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
            return;
        }
        blockEntityUse(event, event.getTarget());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void blockEntityUse(PlayerInteractEvent.EntityInteractSpecific event) {
        blockEntityUse(event, event.getTarget());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void protectPlayerBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && denyDestruction(level, event.getPos())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void protectFromExplosions(ExplosionEvent.Detonate event) {
        if (event.getLevel() instanceof ServerLevel level && ArenaTerrain.get(level).isOpen()) {
            event.getAffectedBlocks().removeIf(pos -> denyDestruction(level, pos));
            event.getAffectedEntities().removeIf(TerrainMod::isProtectedLootEntity);
        }
    }

    public static boolean beforeBlockChange(ServerLevel level, BlockPos pos, BlockState next) {
        if (!level.getServer().isSameThread() || level.isOutsideBuildHeight(pos)) {
            return false;
        }
        ArenaTerrain arena = ArenaTerrain.get(level);
        if (arena.maps.locks(pos) && !arena.isApplyingSnapshot()) return true;
        if (!arena.contains(pos) || arena.isApplyingSnapshot() || !level.hasChunkAt(pos)) {
            return false;
        }
        BlockState previous = level.getBlockState(pos);
        if (previous == next) {
            return false;
        }
        if (arena.isRestoring() || (previous.getBlock() != next.getBlock() && isContainer(level, pos))) {
            return true;
        }
        arena.capture(level, pos, previous);
        return false;
    }

    public static boolean denyDestruction(ServerLevel level, BlockPos pos) {
        if (!level.getServer().isSameThread()) {
            return false;
        }
        ArenaTerrain arena = ArenaTerrain.get(level);
        return (arena.maps.locks(pos) || arena.contains(pos)) && !arena.isApplyingSnapshot() && level.hasChunkAt(pos)
            && (arena.isRestoring() || isContainer(level, pos));
    }

    public static boolean denyDispensing(ServerLevel level, BlockPos pos) {
        return ArenaTerrain.get(level).contains(pos);
    }

    public static boolean isProtectedLootEntity(Entity entity) {
        return isLootEntity(entity) && entity.level() instanceof ServerLevel level
            && ArenaTerrain.get(level).contains(entity.blockPosition());
    }

    private static int beginAtCoordinates(CommandContext<CommandSourceStack> context) {
        return begin(context.getSource(), IntegerArgumentType.getInteger(context, "x1"),
            IntegerArgumentType.getInteger(context, "z1"), IntegerArgumentType.getInteger(context, "x2"),
            IntegerArgumentType.getInteger(context, "z2"));
    }

    private static int beginAtBorder(CommandSourceStack source) {
        var border = source.getLevel().getWorldBorder();
        if (border.getSize() >= 59_999_999 || border.getSize() < 1) {
            source.sendFailure(Component.literal(ArenaMessages.text("terrain_border_required")));
            return 0;
        }
        return begin(source, (int) Math.floor(border.getMinX()), (int) Math.floor(border.getMinZ()),
            (int) Math.ceil(border.getMaxX()) - 1, (int) Math.ceil(border.getMaxZ()) - 1);
    }

    private static int begin(CommandSourceStack source, int x1, int z1, int x2, int z2) {
        ServerLevel level = source.getLevel();
        ArenaTerrain arena = ArenaTerrain.get(level);
        if (arena.isOpen() || arena.maps.busy()) {
            source.sendFailure(Component.literal(ArenaMessages.text("terrain_reset_first")));
            return 0;
        }
        arena.begin(x1, z1, x2, z2);
        for (ServerPlayer player : level.players()) {
            if (arena.contains(player.blockPosition()) && player.containerMenu != player.inventoryMenu) {
                player.closeContainer();
            }
        }
        source.sendSuccess(() -> Component.literal(arena.status()), false);
        return 1;
    }

    private static int reset(CommandSourceStack source) {
        ArenaTerrain arena = ArenaTerrain.get(source.getLevel());
        if (arena.maps.busy() && !arena.nativeRestoring()) return reportFailure(source, arena.maps.status());
        if (matchIsUsing(source.getLevel())) {
            return reportFailure(source, ArenaMessages.text("terrain_match_active"));
        }
        if (!arena.isOpen()) {
            source.sendFailure(Component.literal(ArenaMessages.text("terrain_no_reset")));
            return 0;
        }
        arena.clearLoot(source.getLevel());
        int pending = arena.requestReset();
        source.sendSuccess(() -> Component.literal(pending == 0 ? ArenaMessages.text("terrain_reset_done")
            : ArenaMessages.text("terrain_reset_started", pending)), false);
        return 1;
    }

    private static int scanLoot(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        var arena = ArenaTerrain.get(level);
        return !matchIsUsing(level) && !arena.maps.busy() && arena.startLootScan(level) ? 1 : 0;
    }

    private static int reloadMessages(CommandSourceStack source) {
        if (!ArenaMessages.load()) {
            return reportFailure(source, ArenaMessages.text("config_invalid"));
        }
        ArenaMessages.sync(source.getServer());
        ArenaMessages.refreshSigns(source.getServer());
        source.sendSuccess(() -> ArenaMessages.component("config_reloaded"), false);
        return 1;
    }

    private static int showLootRate(CommandSourceStack source) {
        var arena = ArenaTerrain.get(source.getServer().overworld());
        source.sendSuccess(() -> Component.literal(ArenaMessages.text("loot_point_rates", arena.indoorPointRatePercent(), arena.outdoorPointRatePercent())), false);
        return 1;
    }

    private static int setLootRate(CommandSourceStack source, double indoor, double outdoor) {
        ArenaTerrain.get(source.getServer().overworld()).setAutoPointRates(indoor, outdoor);
        return showLootRate(source);
    }

    private static int shrinkGlow(CommandSourceStack source, Boolean enabled) {
        var match = MatchManager.get(source.getServer().overworld());
        if (enabled != null) {
            match.setShrinkGlow(enabled);
        }
        source.sendSuccess(() -> Component.literal(ArenaMessages.text(match.shrinkGlow() ? "round_glow_on" : "round_glow_off")), false);
        return 1;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> modeChoice(String mode) {
        return Commands.literal(mode).executes(ctx -> {
            var source = ctx.getSource();
            if (!MatchManager.get(source.getServer().overworld()).chooseMode(mode)) {
                return reportFailure(source, "对局进行中，不能切换模式");
            }
            source.sendSuccess(() -> Component.literal("大厅已切换至 " + mode + "，重启或重载配置后恢复默认"), true);
            return 1;
        });
    }

    private static int rating(CommandSourceStack src, boolean top, boolean previous) {
        var level = src.getServer().overworld();
        var id = !top && src.getEntity() instanceof ServerPlayer player ? player.getUUID() : null;
        src.sendSuccess(() -> Component.literal(MatchManager.get(level).rating(level, id, previous)), false);
        return 1;
    }

    private static int startMatch(CommandSourceStack source, boolean test) {
        ServerPlayer player = source.getEntity() instanceof ServerPlayer caller ? caller : null;
        if (player != null && !player.hasPermissions(2)) {
            return reportFailure(source, ArenaMessages.text("round_start_permission"));
        }
        ServerLevel level = source.getServer().overworld();
        String failure = MatchManager.get(level).start(level, player, test);
        if (failure != null) {
            return reportFailure(source, failure);
        }
        return 1;
    }

    private static int finishMatch(CommandSourceStack source, boolean test) {
        if (source.getEntity() instanceof ServerPlayer player && !player.hasPermissions(2)) {
            return reportFailure(source, ArenaMessages.text("round_finish_permission"));
        }
        ServerLevel level = source.getServer().overworld();
        MatchManager match = MatchManager.get(level);
        if (!match.isActive() || test != match.isTesting()) {
            return reportFailure(source, match.isTesting() ? ArenaMessages.text("round_end_test_only")
                : test ? ArenaMessages.text("round_no_test") : ArenaMessages.text("round_no_match"));
        }
        match.finish(level, test ? ArenaMessages.text("round_finish_test") : ArenaMessages.text("round_cancelled"));
        return 1;
    }

    private static boolean matchIsUsing(ServerLevel level) {
        return level == level.getServer().overworld() && MatchManager.get(level).isActive();
    }

    private static int reportFailure(CommandSourceStack source, String message) {
        Component text = Component.literal(message);
        if (source.getEntity() instanceof ServerPlayer player) {
            player.sendSystemMessage(text);
        } else {
            source.sendFailure(text);
        }
        return 0;
    }

    private static boolean isContainer(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(pos) instanceof Container
            || level.getBlockState(pos).getBlock() instanceof EnderChestBlock;
    }

    private static boolean isLootEntity(Entity entity) {
        return entity instanceof ContainerEntity || entity instanceof ItemFrame;
    }

    private static void blockEntityUse(PlayerInteractEvent event, Entity target) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (MatchManager.get(player.getServer().overworld()).startRescue(player, target)) {
            event.setCancellationResult(InteractionResult.SUCCESS);
            event.setCanceled(true);
        } else if (isLootEntity(target)) {
            ArenaTerrain arena = ArenaTerrain.get(player.serverLevel());
            if (arena.contains(target.blockPosition()) || arena.contains(player.blockPosition())) {
                cancelUse(event, player);
            }
        }
    }

    private static void cancelUse(PlayerInteractEvent event, ServerPlayer player) {
        event.setCancellationResult(InteractionResult.FAIL);
        event.setCanceled(true);
        player.displayClientMessage(Component.literal(ArenaMessages.text("terrain_container_disabled")), true);
    }
}
