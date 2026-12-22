package com.dianzhong.lunyi.block;

import com.dianzhong.lunyi.compat.ae2.Ae2Compat;
import com.dianzhong.lunyi.item.BuilderPlan;
import com.dianzhong.lunyi.item.MysteryCoreItem;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModItems;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import org.jetbrains.annotations.Nullable;

/** One server-side validator per globe. Only formation changes need a client update. */
public final class AstralProjectorBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty ACTIVE = BlockStateProperties.POWERED;

    public AstralProjectorBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH).setValue(ACTIVE, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ACTIVE);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(ACTIVE) ? RenderShape.INVISIBLE : RenderShape.MODEL;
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
    public Projector newBlockEntity(BlockPos pos, BlockState state) {
        return new Projector(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide() || type != ModBlocks.ASTRAL_PROJECTOR_BE.get()) return null;
        return (world, pos, current, entity) -> {
            if (entity instanceof Projector owner && current.getValue(ACTIVE)) {
                owner.tickBeehive(world, pos, current.getValue(FACING));
                owner.tickSeedVault(world, pos, current.getValue(FACING));
                owner.tickCatalysis(world, pos, current.getValue(FACING));
                owner.tickExtraction(world, pos, current.getValue(FACING));
                owner.tickNeural(world, pos, current.getValue(FACING));
                owner.tickMobFarm(world, pos, current.getValue(FACING));
            }
            if (Math.floorMod(world.getGameTime() + pos.asLong(), 20) != 0) {
                if (entity instanceof Projector owner && current.getValue(ACTIVE)
                        && owner.volume.fillBatch(world, pos)) owner.setChanged();
                return;
            }
            Direction facing = current.getValue(FACING);
            BuilderPlan plan = BuilderPlan.globe(facing);
            BlockPos origin = pos.relative(facing, -17).below(9);
            // Unloaded chunks are not a broken machine. Wait for the whole footprint.
            for (int cx = (pos.getX() - 17) >> 4; cx <= (pos.getX() + 17) >> 4; cx++) {
                for (int cz = (pos.getZ() - 17) >> 4; cz <= (pos.getZ() + 17) >> 4; cz++) {
                    if (!world.hasChunk(cx, cz)) return;
                }
            }
            if (plan == null) return;
            boolean formed = plan.matches(world, origin);
            // Also migrate already powered globes on their first validation after loading.
            if (formed != current.getValue(ACTIVE) || !(entity instanceof Projector projector) || !projector.checked) {
                AstralPartBlock.apply(world, pos, facing, formed);
                if (entity instanceof Projector owner) {
                    owner.checked = true;
                    if (formed) owner.volume.begin(facing);
                    else {
                        owner.volume.clear(world, pos);
                        owner.setChanged();
                    }
                }
            }
            if (formed != current.getValue(ACTIVE)) {
                world.setBlock(pos, current.setValue(ACTIVE, formed), Block.UPDATE_CLIENTS);
            }
            if (entity instanceof Projector projector) {
                if (formed) {
                    projector.syncNetwork(world, pos, facing);
                } else {
                    projector.disconnectNetwork();
                }
            }
        };
    }

    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof Projector projector) {
            var snapshot = new ArrayList<>(projector.getPatterns());
            for (ItemStack stack : snapshot) {
                if (!stack.isEmpty()) {
                    var drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, stack.copy());
                    drop.setDefaultPickUpDelay();
                    level.addFreshEntity(drop);
                }
            }
            projector.getPatterns().clear();
            var flowerSnapshot = new ArrayList<>(projector.getBeehive().flowers());
            for (ItemStack stack : flowerSnapshot) {
                if (!stack.isEmpty()) {
                    var drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, stack.copy());
                    drop.setDefaultPickUpDelay();
                    level.addFreshEntity(drop);
                }
            }
            projector.getBeehive().flowers().clear();
            for (var crystal : projector.getCatalysis().crystals()) {
                int remaining = crystal.count;
                while (remaining > 0) {
                    ItemStack dropStack = com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge
                            .createBlockStack(crystal.blockItemId, remaining);
                    if (dropStack.isEmpty()) {
                        break;
                    }
                    remaining -= dropStack.getCount();
                    var drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, dropStack);
                    drop.setDefaultPickUpDelay();
                    level.addFreshEntity(drop);
                }
            }
            projector.getCatalysis().clearCrystals();
            for (var model : projector.getNeural().models()) {
                for (int data : model.dataValues) {
                    ItemStack dropStack = com.dianzhong.lunyi.compat.neural.HostileNeuralBridge
                            .createModelStack(model.modelId, data);
                    if (!dropStack.isEmpty()) {
                        var drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, dropStack);
                        drop.setDefaultPickUpDelay();
                        level.addFreshEntity(drop);
                    }
                }
            }
            projector.getNeural().clearModels();
            for (var mob : projector.getMobFarm().mobs()) {
                int remaining = mob.count;
                while (remaining > 0) {
                    ItemStack dropStack = com.dianzhong.lunyi.compat.mobs.MobEggLootBridge
                            .createEggStack(mob.eggItemId, remaining);
                    if (dropStack.isEmpty()) {
                        break;
                    }
                    remaining -= dropStack.getCount();
                    var drop = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, dropStack);
                    drop.setDefaultPickUpDelay();
                    level.addFreshEntity(drop);
                }
            }
            projector.getMobFarm().clearMobs();
            if (!projector.getExtraction().catalysts().isEmpty()) {
                Containers.dropContents(level, pos, projector.getExtraction().catalysts());
            }
        }
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (!level.isClientSide() && !next.is(this)) {
            boolean skipRestore = false;
            if (level.getBlockEntity(pos) instanceof Projector projector) {
                skipRestore = projector.dismantling;
                if (!skipRestore && !projector.mysteryCores.isEmpty())
                    Containers.dropContents(level,pos,projector.mysteryCores);
                projector.volume.clear(level, pos);
                projector.disconnectNetwork();
            }
            if (!skipRestore && state.getValue(ACTIVE) && BuilderPlan.globe(state.getValue(FACING)) != null) {
                AstralPartBlock.apply(level, pos, state.getValue(FACING), false);
            }
        }
        super.onRemove(state, level, pos, next, moved);
    }

    public static final class Projector extends BlockEntity {
        private static final List<Projector> ACTIVE_PROJECTORS = new CopyOnWriteArrayList<>();

        private boolean checked;
        private boolean dismantling;
        private final AstralVolume volume = new AstralVolume();
        @Nullable
        private final Object aeBridge;
        /** 本座星渊仪共享的无上限样板仓（由全部 8 个全息矩阵核心共用）。 */
        private final List<ItemStack> patterns = new ArrayList<>();
        private int patternVersion;
        /** 本座星渊仪共享的无限模拟蜂箱与蜂箱研究数据。 */
        private final AstralBeehiveData beehive = new AstralBeehiveData();
        /** 本座星渊仪共享的无限神秘农业种子库与耕地研究数据。 */
        private final AstralSeedVaultData seedVault = new AstralSeedVaultData();
        /** 本座星渊仪共享的水晶催化仓与水晶研究数据。 */
        private final AstralCatalysisData catalysis = new AstralCatalysisData();
        /** 本座星渊仪共享的工业先锋流体提取仓与「先锋？先锋！」研究数据。 */
        private final AstralExtractionData extraction = new AstralExtractionData();
        /** 本座星渊仪共享的敌对神经网络模拟模块与四阶研究数据。 */
        private final AstralNeuralData neural = new AstralNeuralData();
        /** 本座星渊仪共享的「生灵」刷怪蛋全产物产线模块与四阶原版研究数据。 */
        private final AstralMobFarmData mobFarm = new AstralMobFarmData();
        // One physical socket per biology module (0=bees, 1=seeds, 2=catalysis, 3=extraction, 4=neural, 5=mobs), shared by all eight terminals.
        final SimpleContainer mysteryCores = new SimpleContainer(6);
        private final java.util.Map<String, Boolean> flowerMatchCache = new java.util.HashMap<>();
        private int cachedFlowerRevision = -1;

        public Projector(BlockPos pos, BlockState state) {
            super(ModBlocks.ASTRAL_PROJECTOR_BE.get(), pos, state);
            mysteryCores.addListener(ignored -> setChanged());
            this.extraction.catalysts().addListener(ignored -> setChanged());
            this.aeBridge = Ae2Compat.createAstralGlobeBridge(this);
        }

        public static List<Projector> activeProjectors() {
            return ACTIVE_PROJECTORS;
        }

        public AstralBeehiveData getBeehive() {
            return this.beehive;
        }

        public void beehiveChanged() {
            this.setChanged();
        }

        public AstralSeedVaultData getSeedVault() {
            return this.seedVault;
        }

        public void seedVaultChanged() {
            this.setChanged();
        }

        public AstralCatalysisData getCatalysis() {
            return this.catalysis;
        }

        public void catalysisChanged() {
            this.setChanged();
        }

        public AstralExtractionData getExtraction() {
            return this.extraction;
        }

        public void extractionChanged() {
            this.setChanged();
        }

        public AstralNeuralData getNeural() {
            return this.neural;
        }

        public void neuralChanged() {
            this.setChanged();
        }

        public AstralMobFarmData getMobFarm() {
            return this.mobFarm;
        }

        public void mobFarmChanged() {
            this.setChanged();
        }

        int beeYield() {
            return beehive.productivityMultiplier() * boost(HolographicCoreMenu.CORE_SLOT_BEES);
        }

        int seedYield() {
            return seedVault.yieldMultiplier() * boost(HolographicCoreMenu.CORE_SLOT_SEEDS);
        }

        int catalysisYield(boolean ae2ltLoaded) {
            return catalysis.yieldMultiplier(ae2ltLoaded) * boost(HolographicCoreMenu.CORE_SLOT_CATALYSIS);
        }

        int extractionYield() {
            return extraction.yieldMultiplier() * boost(HolographicCoreMenu.CORE_SLOT_EXTRACTION);
        }

        int neuralYield() {
            return neural.yieldMultiplier() * boost(HolographicCoreMenu.CORE_SLOT_NEURAL);
        }

        int mobFarmYield() {
            return mobFarm.yieldMultiplier() * boost(HolographicCoreMenu.CORE_SLOT_MOBS);
        }

        private int boost(int module) {
            return mysteryCores.getItem(module).is(ModItems.MYSTERY_CORE.get()) ? MysteryCoreItem.MULTIPLIER : 1;
        }

        public boolean isBeeFlowerSatisfied(Level level, AstralBeehiveData.BeeEntry entry) {
            int rev = this.beehive.flowerRevision();
            if (rev != this.cachedFlowerRevision) {
                this.flowerMatchCache.clear();
                this.cachedFlowerRevision = rev;
            }
            return this.flowerMatchCache.computeIfAbsent(entry.key,
                    k -> com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge.matchesAnyFlower(
                            level, entry, this.beehive.flowers()));
        }

        @Nullable
        public HolographicCoreBlock.Core findOnlineCore(Level level, BlockPos anchor, Direction facing) {
            for (BlockPos corePos : AstralPartBlock.corePositions(anchor, facing)) {
                if (level.isLoaded(corePos)
                        && level.getBlockEntity(corePos) instanceof HolographicCoreBlock.Core core
                        && Ae2Compat.isHolographicCoreOnline(core.aeNodeBridge())) {
                    return core;
                }
            }
            return null;
        }

        void tickBeehive(Level level, BlockPos anchor, Direction facing) {
            if (!com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge.isLoaded()) {
                return;
            }
            if (!this.beehive.advanceTick()) {
                return;
            }
            HolographicCoreBlock.Core onlineCore = findOnlineCore(level, anchor, facing);
            if (onlineCore == null) {
                return;
            }
            Object bridge = onlineCore.aeNodeBridge();
            boolean combBlock = this.beehive.isCombBlockUnlocked();
            int prodMult = beeYield();
            boolean autoCentrifuge = this.beehive.isAutoCentrifugeActive();

            for (AstralBeehiveData.BeeEntry entry : this.beehive.bees()) {
                if (!isBeeFlowerSatisfied(level, entry)) {
                    continue;
                }
                var outputs = com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge.computeCycleOutputs(
                        level, entry, combBlock, prodMult, autoCentrifuge);
                for (var out : outputs) {
                    if (out.item() != null && out.amount() > 0L) {
                        Ae2Compat.insertItemToCoreNetwork(bridge, out.item(), out.amount());
                    } else if (out.fluid() != null && out.amount() > 0L) {
                        Ae2Compat.insertFluidToCoreNetwork(bridge, out.fluid(), out.amount());
                    }
                }
            }
        }

        void tickSeedVault(Level level, BlockPos anchor, Direction facing) {
            if (!this.seedVault.advanceTick()) {
                return;
            }
            HolographicCoreBlock.Core onlineCore = findOnlineCore(level, anchor, facing);
            if (onlineCore == null) {
                return;
            }
            Object bridge = onlineCore.aeNodeBridge();
            long yieldMult = seedYield();
            ServerLevel serverLevel = level instanceof ServerLevel sl ? sl : null;
            for (AstralSeedVaultData.SeedEntry entry : this.seedVault.seeds()) {
                var resolved = com.dianzhong.lunyi.compat.seeds.GrowableSeedBridge
                        .resolveOutputs(serverLevel, entry);
                if (!resolved.isValid()) {
                    continue;
                }
                long amount = AstralSeedVaultData.saturatingMul(entry.count, yieldMult);
                if (amount <= 0L) {
                    continue;
                }
                for (ItemStack primary : resolved.primaryOutputs()) {
                    if (!primary.isEmpty()) {
                        Ae2Compat.insertItemToCoreNetwork(bridge, primary, amount);
                    }
                }
                if (resolved.selfToggleable() && entry.outputSeed && !resolved.selfOutput().isEmpty()) {
                    Ae2Compat.insertItemToCoreNetwork(bridge, resolved.selfOutput(), amount);
                }
            }
        }

        void tickCatalysis(Level level, BlockPos anchor, Direction facing) {
            boolean ae2ltLoaded = com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge.isAe2ltLoaded();
            if (!this.catalysis.advanceTick(ae2ltLoaded)) {
                return;
            }
            HolographicCoreBlock.Core onlineCore = findOnlineCore(level, anchor, facing);
            if (onlineCore == null) {
                return;
            }
            Object bridge = onlineCore.aeNodeBridge();
            long yieldMult = catalysisYield(ae2ltLoaded);
            for (AstralCatalysisData.CrystalEntry entry : this.catalysis.crystals()) {
                ItemStack crystalTemplate = com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge
                        .resolveCrystalTemplate(level, entry);
                if (crystalTemplate.isEmpty()) {
                    continue;
                }
                long amount = AstralSeedVaultData.saturatingMul(entry.count, yieldMult);
                if (amount > 0L) {
                    Ae2Compat.insertItemToCoreNetwork(bridge, crystalTemplate, amount);
                }
            }
        }

        void tickExtraction(Level level, BlockPos anchor, Direction facing) {
            if (!com.dianzhong.lunyi.compat.extraction.IndustrialForegoingBridge.isLoaded()) {
                return;
            }
            if (!this.extraction.advanceTick()) {
                return;
            }
            HolographicCoreBlock.Core onlineCore = findOnlineCore(level, anchor, facing);
            if (onlineCore == null) {
                return;
            }
            Object bridge = onlineCore.aeNodeBridge();
            boolean ifeuLoaded = com.dianzhong.lunyi.compat.extraction.IndustrialForegoingBridge.isIfeuLoaded();
            long yieldMult = extractionYield();
            var outputs = com.dianzhong.lunyi.compat.extraction.IndustrialForegoingBridge
                    .resolveActiveOutputs(this.extraction.catalysts(), ifeuLoaded);
            for (var out : outputs) {
                long amount = AstralSeedVaultData.saturatingMul(out.baseAmount(), yieldMult);
                if (amount > 0L && !out.fluid().isEmpty()) {
                    Ae2Compat.insertFluidToCoreNetwork(bridge, out.fluid(), amount);
                }
            }
        }

        void tickNeural(Level level, BlockPos anchor, Direction facing) {
            if (!com.dianzhong.lunyi.compat.neural.HostileNeuralBridge.isLoaded()) {
                return;
            }
            if (!this.neural.advanceTick()) {
                return;
            }
            HolographicCoreBlock.Core onlineCore = findOnlineCore(level, anchor, facing);
            if (onlineCore == null) {
                return;
            }
            Object bridge = onlineCore.aeNodeBridge();
            long yieldMult = neuralYield();
            boolean anyUpgraded = false;
            boolean anyTierChanged = false;
            for (AstralNeuralData.ModelEntry entry : this.neural.models()) {
                var result = com.dianzhong.lunyi.compat.neural.HostileNeuralBridge
                        .simulateAndUpgradeCycle(entry, yieldMult, level.random);
                for (var out : result.outputs()) {
                    if (!out.stack().isEmpty() && out.amount() > 0L) {
                        Ae2Compat.insertItemToCoreNetwork(bridge, out.stack(), out.amount());
                    }
                }
                if (result.upgraded()) {
                    anyUpgraded = true;
                }
                if (result.tierChanged()) {
                    anyTierChanged = true;
                }
            }
            if (anyTierChanged || (anyUpgraded && (this.neural.intervalTicks() >= 10 || level.getGameTime() % 10L == 0L))) {
                this.neural.markChanged();
            }
            if (anyUpgraded) {
                this.setChanged();
            }
        }

        void tickMobFarm(Level level, BlockPos anchor, Direction facing) {
            if (!(level instanceof ServerLevel serverLevel)) {
                return;
            }
            if (!this.mobFarm.advanceTick()) {
                return;
            }
            HolographicCoreBlock.Core onlineCore = findOnlineCore(level, anchor, facing);
            if (onlineCore == null) {
                return;
            }
            Object bridge = onlineCore.aeNodeBridge();
            long yieldMult = mobFarmYield();
            for (AstralMobFarmData.MobEntry entry : this.mobFarm.mobs()) {
                var outputs = com.dianzhong.lunyi.compat.mobs.MobEggLootBridge
                        .computeCycleOutputs(serverLevel, entry, yieldMult);
                for (var out : outputs) {
                    if (!out.stack().isEmpty() && out.amount() > 0L) {
                        Ae2Compat.insertItemToCoreNetwork(bridge, out.stack(), out.amount());
                    }
                }
            }
        }

        public List<ItemStack> getPatterns() {
            return this.patterns;
        }

        public int getPatternVersion() {
            return this.patternVersion;
        }

        public boolean isPrimaryCore(BlockPos corePos) {
            Direction facing = this.getBlockState().getValue(FACING);
            List<BlockPos> cores = AstralPartBlock.corePositions(this.worldPosition, facing);
            return !cores.isEmpty() && cores.getFirst().equals(corePos);
        }

        /**
         * 一键拆除整座星渊仪并将所有构成方块、样板与花库直接存入当前在线的 ME 网络。
         */
        public boolean dismantleToAe(ServerPlayer player) {
            if (!(this.level instanceof ServerLevel world) || this.isRemoved()
                    || !this.getBlockState().getValue(ACTIVE)) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.dismantle_not_formed")
                        .withStyle(ChatFormatting.RED), true);
                return false;
            }
            Direction facing = this.getBlockState().getValue(FACING);
            BuilderPlan plan = BuilderPlan.globe(facing);
            if (plan == null) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.builder.missing")
                        .withStyle(ChatFormatting.RED), true);
                return false;
            }
            for (int cx = (this.worldPosition.getX() - 17) >> 4; cx <= (this.worldPosition.getX() + 17) >> 4; cx++) {
                for (int cz = (this.worldPosition.getZ() - 17) >> 4; cz <= (this.worldPosition.getZ() + 17) >> 4; cz++) {
                    if (!world.hasChunk(cx, cz)) {
                        player.displayClientMessage(Component.translatable("message.ae2_lunyi.dismantle.unloaded")
                                .withStyle(ChatFormatting.RED), true);
                        return false;
                    }
                }
            }
            HolographicCoreBlock.Core onlineCore = findOnlineCore(world, this.worldPosition, facing);
            if (onlineCore == null) {
                player.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.dismantle_no_ae")
                        .withStyle(ChatFormatting.RED), true);
                return false;
            }
            Object bridge = onlineCore.aeNodeBridge();
            BlockPos origin = this.worldPosition.relative(facing, -17).below(9);

            List<BlockPos> toRemove = new ArrayList<>(plan.blocks().size());
            List<BlockPos> corePositions = new ArrayList<>(8);
            Map<Item, Integer> bill = new LinkedHashMap<>();
            for (var cell : plan.blocks()) {
                BlockPos pos = origin.offset(cell.offset());
                if (!world.getWorldBorder().isWithinBounds(pos) || !world.mayInteract(player, pos)) {
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.builder.protected",
                            pos.toShortString()).withStyle(ChatFormatting.RED), true);
                    return false;
                }
                BlockState actual = world.getBlockState(pos);
                if (!BuilderPlan.same(actual, cell.state())) {
                    continue;
                }
                if (!pos.equals(this.worldPosition)) {
                    toRemove.add(pos);
                    if (actual.getBlock() instanceof HolographicCoreBlock) {
                        corePositions.add(pos);
                    }
                }
                Item item = cell.state().getBlock().asItem();
                if (item != Items.AIR) {
                    bill.merge(item, 1, Integer::sum);
                }
            }

            List<ItemStack> extraStacks = new ArrayList<>(this.patterns.size() + this.beehive.flowers().size());
            for (ItemStack s : this.patterns) {
                if (!s.isEmpty()) extraStacks.add(s.copy());
            }
            for (ItemStack s : this.beehive.flowers()) {
                if (!s.isEmpty()) extraStacks.add(s.copy());
            }
            for (ItemStack s : mysteryCores.getItems()) {
                if (!s.isEmpty()) extraStacks.add(s.copy());
            }
            for (ItemStack s : this.extraction.catalysts().getItems()) {
                if (!s.isEmpty()) extraStacks.add(s.copy());
            }
            for (var crystal : this.catalysis.crystals()) {
                int remaining = crystal.count;
                while (remaining > 0) {
                    ItemStack st = com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge
                            .createBlockStack(crystal.blockItemId, remaining);
                    if (st.isEmpty()) {
                        break;
                    }
                    remaining -= st.getCount();
                    extraStacks.add(st);
                }
            }
            for (var model : this.neural.models()) {
                for (int data : model.dataValues) {
                    ItemStack st = com.dianzhong.lunyi.compat.neural.HostileNeuralBridge
                            .createModelStack(model.modelId, data);
                    if (!st.isEmpty()) {
                        extraStacks.add(st);
                    }
                }
            }
            for (var mob : this.mobFarm.mobs()) {
                int remaining = mob.count;
                while (remaining > 0) {
                    ItemStack st = com.dianzhong.lunyi.compat.mobs.MobEggLootBridge
                            .createEggStack(mob.eggItemId, remaining);
                    if (st.isEmpty()) {
                        break;
                    }
                    remaining -= st.getCount();
                    extraStacks.add(st);
                }
            }

            // 预检 AE 存储空间（模拟写入），空间不足时不破坏任何方块
            for (var entry : bill.entrySet()) {
                long sim = Ae2Compat.insertItemToCoreNetwork(bridge, new ItemStack(entry.getKey()), entry.getValue(), true);
                if (sim < entry.getValue()) {
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.dismantle.storage_full")
                            .withStyle(ChatFormatting.RED), true);
                    return false;
                }
            }
            for (ItemStack extra : extraStacks) {
                long sim = Ae2Compat.insertItemToCoreNetwork(bridge, extra, extra.getCount(), true);
                if (sim < extra.getCount()) {
                    player.displayClientMessage(Component.translatable("message.ae2_lunyi.dismantle.storage_full")
                            .withStyle(ChatFormatting.RED), true);
                    return false;
                }
            }

            // 趁核心仍在线时将全部结构方块与内置样板/花朵直接写入 ME 网络（任何极端溢出回退至背包，绝不吞物品）
            long totalReturned = 0L;
            for (var entry : bill.entrySet()) {
                Item item = entry.getKey();
                int count = entry.getValue();
                long ins = Ae2Compat.insertItemToCoreNetwork(bridge, new ItemStack(item), count, false);
                totalReturned += ins;
                int rest = (int) Math.max(0L, count - ins);
                while (rest > 0) {
                    int batch = Math.min(rest, item.getDefaultMaxStackSize());
                    player.getInventory().placeItemBackInInventory(new ItemStack(item, batch));
                    rest -= batch;
                }
            }
            for (ItemStack extra : extraStacks) {
                int count = extra.getCount();
                long ins = Ae2Compat.insertItemToCoreNetwork(bridge, extra, count, false);
                totalReturned += ins;
                int rest = (int) Math.max(0L, count - ins);
                if (rest > 0) {
                    player.getInventory().placeItemBackInInventory(extra.copyWithCount(rest));
                }
            }

            this.patterns.clear();
            this.beehive.flowers().clear();
            this.catalysis.clearCrystals();
            this.neural.clearModels();
            this.mobFarm.clearMobs();
            this.extraction.catalysts().clearContent();
            mysteryCores.clearContent();
            this.dismantling = true;
            this.volume.clear(world, this.worldPosition);
            this.disconnectNetwork();

            BlockState air = Blocks.AIR.defaultBlockState();
            int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
            for (BlockPos pos : toRemove) {
                world.setBlock(pos, air, flags);
            }
            for (BlockPos corePos : corePositions) {
                world.updateNeighborsAt(corePos, Blocks.AIR);
            }
            world.setBlock(this.worldPosition, air, flags);

            world.playSound(null, this.worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 0.9F);
            player.displayClientMessage(Component.translatable("message.ae2_lunyi.astral.dismantled", totalReturned)
                    .withStyle(ChatFormatting.AQUA), true);
            return true;
        }

        public void patternsChanged() {
            this.patternVersion++;
            this.setChanged();
            refreshAePatternProvider();
        }

        public void refreshAePatternProvider() {
            if (this.level == null || this.level.isClientSide()) {
                return;
            }
            Direction facing = this.getBlockState().getValue(FACING);
            for (BlockPos pos : AstralPartBlock.corePositions(this.worldPosition, facing)) {
                if (this.level.isLoaded(pos)
                        && this.level.getBlockEntity(pos) instanceof HolographicCoreBlock.Core core) {
                    Ae2Compat.requestAstralPatternsUpdate(core.aeNodeBridge());
                }
            }
        }

        void syncNetwork(Level level, BlockPos anchor, Direction facing) {
            Ae2Compat.syncAstralGlobeNetwork(this.aeBridge, level, AstralPartBlock.corePositions(anchor, facing));
        }

        void disconnectNetwork() {
            Ae2Compat.disconnectAstralGlobeNetwork(this.aeBridge);
        }

        @Override
        public void onLoad() {
            super.onLoad();
            if (this.level != null && !this.level.isClientSide() && !ACTIVE_PROJECTORS.contains(this)) {
                ACTIVE_PROJECTORS.add(this);
            }
        }

        @Override
        public void onChunkUnloaded() {
            super.onChunkUnloaded();
            ACTIVE_PROJECTORS.remove(this);
            disconnectNetwork();
        }

        @Override
        public void setRemoved() {
            super.setRemoved();
            ACTIVE_PROJECTORS.remove(this);
            disconnectNetwork();
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            volume.save(tag);
            ListTag list = new ListTag();
            for (ItemStack stack : this.patterns) {
                if (stack.isEmpty()) {
                    continue;
                }
                try {
                    list.add(stack.save(registries));
                } catch (Throwable t) {
                    com.dianzhong.lunyi.ae2lunyi.LOGGER.warn("Skipping un-saveable astral pattern", t);
                }
            }
            tag.put("astralPatterns", list);
            this.beehive.save(tag, registries);
            this.seedVault.save(tag);
            this.catalysis.save(tag);
            this.extraction.save(tag, registries);
            this.neural.save(tag);
            this.mobFarm.save(tag);
            tag.put("mysteryCores",ContainerHelper.saveAllItems(new CompoundTag(),mysteryCores.getItems(),registries));
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            volume.load(tag);
            this.patterns.clear();
            ListTag list = tag.getList("astralPatterns", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                ItemStack stack = ItemStack.parseOptional(registries, list.getCompound(i));
                if (!stack.isEmpty()) {
                    this.patterns.add(stack);
                }
            }
            this.beehive.load(tag, registries);
            this.seedVault.load(tag);
            this.catalysis.load(tag);
            this.extraction.load(tag, registries);
            this.neural.load(tag);
            this.mobFarm.load(tag);
            mysteryCores.getItems().clear();
            ContainerHelper.loadAllItems(tag.getCompound("mysteryCores"),mysteryCores.getItems(),registries);
            this.flowerMatchCache.clear();
            this.cachedFlowerRevision = -1;
        }
    }
}
