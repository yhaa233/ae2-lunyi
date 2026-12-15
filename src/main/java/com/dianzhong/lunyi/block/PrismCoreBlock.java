package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.world.PrismTravel;
import com.dianzhong.lunyi.world.PrismRealm;
import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

public final class PrismCoreBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final IntegerProperty PHASE = IntegerProperty.create("phase", 0, 3);
    public static final int IDLE = 0, FORMING = 1, ACTIVE = 2, RESTORING = 3;
    private static final int FLAGS = UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE;
    private static final int BATCH = 1536;

    public PrismCoreBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(PHASE, IDLE));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PHASE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(PHASE) == ACTIVE ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (state.getValue(PHASE) != ACTIVE) return InteractionResult.PASS;
        if (player instanceof ServerPlayer serverPlayer && level.getBlockEntity(pos) instanceof Core core) {
            serverPlayer.openMenu(new SimpleMenuProvider((id,inv,p) -> new PrismMenu(id,core),
                    Component.translatable("block.ae2_lunyi.prism_core")));
        }
        return InteractionResult.sidedSuccess(level.isClientSide());
    }

    @Override
    public Core newBlockEntity(BlockPos pos, BlockState state) {
        return new Core(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != ModBlocks.PRISM_CORE_BE.get()) return null;
        return (world, pos, current, entity) -> ((Core) entity).tick(world, current);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide() && !next.is(this) && state.getValue(PHASE) != IDLE) {
            // No future ticker after removal. Restore only matching parts, including a partial conversion.
            boolean skipRestore = false;
            if (level.getBlockEntity(pos) instanceof Core core) {
                skipRestore = core.dismantling;
                core.platforms.clear(level, pos);
            }
            if (!skipRestore) {
                var parts = parts(state.getValue(FACING));
                for (var part : parts) part.restore(level, pos.offset(part.offset));
            }
        }
        super.onRemove(state, level, pos, next, moved);
    }

    private record Part(BlockPos offset, BlockState plain, BlockState hidden) {
        boolean matches(BlockState state) {
            // Older saves only enabled collision on the centre of the lens.
            return state == hidden || state.getBlock() instanceof PrismPartBlock && PrismPartBlock.original(state) == plain;
        }

        void restore(Level level, BlockPos pos) {
            if (matches(level.getBlockState(pos))) level.setBlock(pos, plain, FLAGS);
        }
    }

    private static final Map<Direction, List<Part>> PARTS = new EnumMap<>(Direction.class);

    private static List<Part> parts(Direction facing) {
        return PARTS.computeIfAbsent(facing, dir -> {
            var plan = BuilderPlan.prism(dir);
            if (plan == null) return List.of();
            var lens = BlockPos.ZERO.relative(dir, BuilderPlan.PRISM_FRONT).above(16);
            return plan.blocks().stream().filter(b -> !b.offset().equals(lens)).map(b -> {
                var p = b.offset().subtract(lens);
                return new Part(p, b.state(), PrismPartBlock.hide(b.state(), PrismPlatforms.walkable(p)));
            }).toList();
        });
    }

    public static final class Core extends BlockEntity {
        // A reload restarts this cursor. Each conversion is idempotent.
        private int cursor;
        private final PrismPlatforms platforms = new PrismPlatforms();
        private final PrismCharge charge = new PrismCharge(this::setChanged);
        private PrismCharge.Network network;
        private GlobalPos wireless;
        private boolean portsReady;
        private boolean ticketHeld;
        private boolean dismantling;

        public PrismCharge charge() { return charge; }
        public PrismCharge.Network network() { return network; }
        public PrismCharge.Network ensureNetwork() {
            if (network == null && !isRemoved()) {
                network = Ae2Compat.prismNetwork(this);
            }
            return network;
        }
        public GlobalPos wireless() { return wireless; }
        public boolean active() { return !isRemoved() && getBlockState().getValue(PHASE) == ACTIVE; }
        public boolean isAeOnline() {
            if (!(level instanceof ServerLevel) || !active()) return false;
            connect();
            var net = ensureNetwork();
            return net != null && net.online(wireless);
        }
        public void bind(GlobalPos target) {
            wireless = target;
            charge.disconnect();
            setChanged();
        }

        private void connect() {
            if (level == null || level.isClientSide()) return;
            var net = ensureNetwork();
            if (net != null) net.connectCore();
            if (portsReady) return;
            var me = worldPosition.below(16);
            if (!level.isLoaded(me.east(3))) return;
            for (int i = 1; i <= 2; i++) {
                var pos = i == 1 ? me : me.east(3);
                var old = level.getBlockState(pos);
                if (!(old.getBlock() instanceof PrismPartBlock)) return;
                if (old.getValue(PrismPartBlock.PORT) != i)
                    level.setBlock(pos,old.setValue(PrismPartBlock.PORT,i),FLAGS);
                level.invalidateCapabilities(pos);
            }
            if (net != null) net.connect();
            portsReady = true;
        }

        private void disconnectPorts() {
            if (network != null) network.disconnectPorts();
            if (portsReady && level != null) {
                level.invalidateCapabilities(worldPosition.below(16));
                level.invalidateCapabilities(worldPosition.below(16).east(3));
            }
            portsReady = false;
            charge.disconnect();
        }

        private void disconnect() {
            if (network != null) network.destroy();
            network = null;
            if (level != null) {
                level.invalidateCapabilities(worldPosition);
                if (portsReady) {
                    level.invalidateCapabilities(worldPosition.below(16));
                    level.invalidateCapabilities(worldPosition.below(16).east(3));
                }
            }
            portsReady = false;
            charge.disconnect();
        }

        private void keepLoaded(boolean keep) {
            if (ticketHeld == keep || !(level instanceof ServerLevel server)) return;
            PrismChunks.force(server,worldPosition,keep);
            ticketHeld = keep;
        }

        @Override public void onLoad() {
            super.onLoad();
            level.getData(ModBlocks.PRISM_CORES.get()).add(this);
            if (!level.isClientSide()) {
                var net = ensureNetwork();
                if (net != null) net.connectCore();
            }
        }

        private void untrack() {
            if (level != null && level.hasData(ModBlocks.PRISM_CORES.get()))
                level.getData(ModBlocks.PRISM_CORES.get()).remove(this);
        }

        @Override public void onChunkUnloaded() {
            untrack();
            // Chunk teardown also calls setRemoved. Leave the saved ticket intact on shutdown.
            ticketHeld = false;
            disconnect();
            super.onChunkUnloaded();
        }

        @Override public void setRemoved() {
            untrack();
            keepLoaded(false);
            disconnect();
            super.setRemoved();
        }

        @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            var tag = new CompoundTag();
            tag.putLong("prismIgnition",charge.start());
            return tag;
        }

        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        private void sync() {
            level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),UPDATE_CLIENTS);
        }

        boolean launch(ServerPlayer player) {
            if (!(level instanceof ServerLevel world) || !active() || charge.start() >= 0
                    || charge.charge() < com.dianzhong.lunyi.Config.prismJumpCost()) return false;
            if (!loaded(world)
                    || !intact(world,parts(getBlockState().getValue(FACING)),true)) {
                player.sendSystemMessage(Component.translatable("message.ae2_lunyi.prism.unloaded"));
                return false;
            }
            if (world.getServer().getLevel(PrismRealm.KEY) == null) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism_sea.missing"),true);
                return false;
            }
            if (!charge.ignite(world.getGameTime())) return false;
            sync();
            world.playSound(null,worldPosition,SoundEvents.BEACON_ACTIVATE,SoundSource.BLOCKS,3F,.55F);
            player.sendSystemMessage(Component.translatable("message.ae2_lunyi.prism.launch"));
            return true;
        }

        boolean ascend(ServerPlayer player) {
            if (!(level instanceof ServerLevel world) || !PrismJump.open(charge.elapsed(world.getGameTime()))) return false;
            var deck = PrismTravel.findLanding(world,worldPosition.above(PrismJump.DECK).south(12));
            if (deck == null || deck.getY() != worldPosition.getY()+PrismJump.DECK) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism_sea.blocked"),true);
                return false;
            }
            player.teleportTo(world,deck.getX()+.5,deck.getY(),deck.getZ()+.5,180,-12);
            player.resetFallDistance();
            player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            return true;
        }

        boolean dismantleToAe(ServerPlayer player) {
            if (!(level instanceof ServerLevel world) || !active()) return false;
            if (charge.start() >= 0) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism.dismantle_busy")
                        .withStyle(ChatFormatting.RED), true);
                return false;
            }
            connect();
            if (network == null || !network.online(wireless)) {
                String key = wireless == null
                        ? "message.ae2_lunyi.prism.dismantle_no_ae"
                        : "message.ae2_lunyi.prism.dismantle_ae_offline";
                player.displayClientMessage(Component.translatable(key).withStyle(ChatFormatting.RED), true);
                return false;
            }
            if (!loaded(world)) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.dismantle.unloaded")
                        .withStyle(ChatFormatting.RED), true);
                return false;
            }
            if (!world.getWorldBorder().isWithinBounds(worldPosition) || !world.mayInteract(player, worldPosition)) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.builder.protected",
                        worldPosition.toShortString()).withStyle(ChatFormatting.RED), true);
                return false;
            }

            var parts = parts(getBlockState().getValue(FACING));
            List<BlockPos> toRemove = new ArrayList<>(parts.size());
            Map<Item, Integer> bill = new LinkedHashMap<>();
            for (var part : parts) {
                BlockPos pos = worldPosition.offset(part.offset);
                if (!world.getWorldBorder().isWithinBounds(pos) || !world.mayInteract(player, pos)) {
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.builder.protected",
                            pos.toShortString()).withStyle(ChatFormatting.RED), true);
                    return false;
                }
                BlockState actual = world.getBlockState(pos);
                if (!part.matches(actual) && actual != part.plain) continue;
                toRemove.add(pos);
                Item item = part.plain.getBlock().asItem();
                if (item != Items.AIR) {
                    bill.merge(item, 1, Integer::sum);
                }
            }
            bill.merge(ModBlocks.PRISM_CORE_ITEM.get(), 1, Integer::sum);

            // 预检 AE 存储空间，空间不足时不破坏任何方块
            for (var entry : bill.entrySet()) {
                long sim = network.insertItem(entry.getKey(), entry.getValue(), true);
                if (sim < entry.getValue()) {
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.dismantle.storage_full")
                            .withStyle(ChatFormatting.RED), true);
                    return false;
                }
            }

            // 趁网络节点仍在线时写入全部结构方块（极端溢出回退至背包，绝不吞物品）
            long totalReturned = 0L;
            for (var entry : bill.entrySet()) {
                Item item = entry.getKey();
                int count = entry.getValue();
                long ins = network.insertItem(item, count, false);
                totalReturned += ins;
                int rest = (int) Math.max(0L, count - ins);
                while (rest > 0) {
                    int batch = Math.min(rest, item.getDefaultMaxStackSize());
                    player.getInventory().placeItemBackInInventory(new ItemStack(item, batch));
                    rest -= batch;
                }
            }

            dismantling = true;
            keepLoaded(false);
            disconnect();
            charge.stop();
            platforms.clear(world, worldPosition);

            BlockState air = Blocks.AIR.defaultBlockState();
            for (BlockPos pos : toRemove) {
                world.setBlock(pos, air, FLAGS);
            }
            world.updateNeighborsAt(worldPosition.below(16), Blocks.AIR);
            world.updateNeighborsAt(worldPosition.below(16).east(3), Blocks.AIR);
            world.setBlock(worldPosition, air, FLAGS);

            world.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 0.85F);
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.prism.dismantled", totalReturned)
                    .withStyle(ChatFormatting.AQUA), true);
            return true;
        }

        private void drive(ServerLevel world) {
            connect();
            long now = world.getGameTime(), t = charge.elapsed(now);
            if (t >= PrismJump.END) {
                charge.stop();
                sync();
            }
            charge.tick(network,wireless,now);
            var top = worldPosition.above(PrismJump.DECK);
            if (t == PrismJump.PEAK) {
                world.playSound(null,top,SoundEvents.LIGHTNING_BOLT_THUNDER,SoundSource.BLOCKS,10F,.67F);
                world.playSound(null,top,SoundEvents.GENERIC_EXPLODE.value(),SoundSource.BLOCKS,9F,.68F);
            }
            if (!PrismJump.open(t)) return;
            for (var player : List.copyOf(world.players())) {
                if (player.isSpectator() || !player.isAlive() || player.isPassenger()) continue;
                if (t == PrismJump.OPEN && player.distanceToSqr(worldPosition.getCenter()) < 160*160)
                    player.sendSystemMessage(Component.translatable("message.ae2_lunyi.prism.open"));
                if (PrismJump.touches(player.getX()-top.getX()-.5,player.getY()-worldPosition.getY(),
                        player.getZ()-top.getZ()-.5) && !player.isOnPortalCooldown()) {
                    if (PrismTravel.travel(player,PrismChunks.returnPoint(worldPosition)) != 0) player.setPortalCooldown();
                    else player.setPortalCooldown(20);
                }
            }
        }

        public Core(BlockPos pos, BlockState state) {
            super(ModBlocks.PRISM_CORE_BE.get(), pos, state);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            platforms.save(tag);
            charge.save(tag);
            if (wireless != null) {
                tag.putString("prismNetworkDimension",wireless.dimension().location().toString());
                tag.putLong("prismNetworkPos",wireless.pos().asLong());
            }
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            platforms.load(tag);
            charge.load(tag);
            var dim = ResourceLocation.tryParse(tag.getString("prismNetworkDimension"));
            wireless = dim == null || !tag.contains("prismNetworkPos") ? null : GlobalPos.of(
                    ResourceKey.create(Registries.DIMENSION,dim),BlockPos.of(tag.getLong("prismNetworkPos")));
        }

        private void change(Level level, BlockState state, int phase) {
            cursor = 0;
            if (phase == RESTORING) {
                keepLoaded(false);
                disconnectPorts();
                charge.stop();
                platforms.clear(level, worldPosition);
                setChanged();
            }
            level.setBlock(worldPosition, state.setValue(PHASE, phase), FLAGS);
        }

        private boolean loaded(Level world) {
            int x = worldPosition.getX(), z = worldPosition.getZ();
            for (int cx = (x-58)>>4; cx <= (x+58)>>4; cx++)
                for (int cz = (z-58)>>4; cz <= (z+58)>>4; cz++)
                    if (!world.hasChunk(cx, cz)) return false;
            return true;
        }

        private boolean intact(Level world, List<Part> parts, boolean hidden) {
            var p = new BlockPos.MutableBlockPos();
            for (var part : parts) {
                p.setWithOffset(worldPosition, part.offset);
                var actual = world.getBlockState(p);
                if (hidden ? !part.matches(actual) : actual != part.plain) return false;
            }
            return !parts.isEmpty();
        }

        void tick(Level world, BlockState state) {
            int phase = state.getValue(PHASE);
            keepLoaded(phase == ACTIVE);
            boolean validate = (world.getGameTime()+worldPosition.asLong()) % 40 == 0;
            if (phase == ACTIVE && level instanceof ServerLevel server) drive(server);
            if (!validate && (phase == IDLE || phase == ACTIVE && !platforms.pending())) return;
            if (!loaded(world)) return;
            var facing = state.getValue(FACING);
            var parts = parts(facing);
            if (parts.isEmpty()) return;
            if (phase == IDLE) {
                if (intact(world, parts, false)) {
                    change(world, state, FORMING);
                } else if (world.getBlockState(worldPosition.above(100)).is(Blocks.PEARLESCENT_FROGLIGHT)) {
                    // An old vanilla build may have been placed with a random jigsaw rotation.
                    for (var dir : Direction.Plane.HORIZONTAL) {
                        if (dir != facing && intact(world, parts(dir), false)) {
                            change(world, state.setValue(FACING, dir), FORMING);
                            break;
                        }
                    }
                }
            } else if (phase == ACTIVE) {
                if (validate && !intact(world, parts, true)) {
                    change(world, state, RESTORING);
                } else if (platforms.pending() && platforms.fill(world, worldPosition, facing)) {
                    setChanged();
                }
            } else {
                int end = Math.min(parts.size(), cursor+BATCH);
                for (; cursor < end; cursor++) {
                    var part = parts.get(cursor);
                    var p = worldPosition.offset(part.offset);
                    if (phase == RESTORING) {
                        part.restore(world, p);
                    } else {
                        var old = world.getBlockState(p);
                        if (part.matches(old)) continue;
                        if (old != part.plain || !world.setBlock(p, part.hidden, FLAGS)) {
                            change(world, state, RESTORING);
                            return;
                        }
                    }
                }
                if (cursor == parts.size())
                    change(world, state, phase == RESTORING ? IDLE : intact(world, parts, true) ? ACTIVE : RESTORING);
            }
        }
    }
}
