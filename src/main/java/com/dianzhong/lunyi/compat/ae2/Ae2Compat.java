package com.dianzhong.lunyi.compat.ae2;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.entity.WheelchairEntity;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;

/**
 * AE2 兼容层的入口。这个类里<b>没有任何 AE2 类型</b>，
 * 所以即使玩家没装 AE2，加载它也不会炸；只有在确认 AE2 存在时才会去碰
 * {@link Ae2Terminal}（那个类才有 AE2 类型）。
 * <p>
 * 外面还包了一层 {@code catch (Throwable)}：JVM 校验/解析 {@link Ae2Terminal} 是懒的，
 * 但万一在某个环境下提前触发了链接，也只会静默降级而不是崩掉整个游戏。
 */
public final class Ae2Compat {
    public static final String AE2_MODID = "ae2";

    private Ae2Compat() {}

    public static boolean isAvailable() {
        ModList modList = ModList.get();
        return modList != null && modList.isLoaded(AE2_MODID);
    }

    public static com.dianzhong.lunyi.item.InfiniteStorageCellItem createInfiniteStorageCellItem() {
        if (isAvailable()) {
            try {
                return new Ae2InfiniteStorageCellItem();
            } catch (Throwable t) {
                logOnce("create infinite storage cell item", t);
            }
        }
        return new com.dianzhong.lunyi.item.InfiniteStorageCellItem();
    }

    public static void registerInfiniteStorageCell() {
        if (isAvailable()) {
            InfiniteStorageCell.register();
            VoidPhaseCell.register();
            try {
                TwinStarStorageCompat.registerIfPresent();
            } catch (LinkageError | RuntimeException t) {
                logOnce("register twinstar storage compat", t);
            }
        }
    }

    public static void registerNetworkPayloads(net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent event) {
        if (!isAvailable()) {
            return;
        }
        try {
            event.registrar("1").optional()
                    .playToClient(GalaxyBigAmountSyncPayload.TYPE, GalaxyBigAmountSyncPayload.STREAM_CODEC,
                            (payload, context) -> context.enqueueWork(() -> GalaxyBigAmountClientCache.apply(payload)));
            LunyiPlannerNetwork.register(event);
        } catch (Throwable t) {
            logOnce("register big amount sync payload", t);
        }
    }

    public static void clearPlannerSessions() {
        if (!isAvailable()) {
            return;
        }
        try {
            LunyiPlannerSessionManager.clearAll();
        } catch (Throwable t) {
            logOnce("clear planner sessions", t);
        }
    }

    public static void clearPlannerPlayer(java.util.UUID playerId) {
        if (!isAvailable() || playerId == null) {
            return;
        }
        try {
            LunyiPlannerSessionManager.clearPlayer(playerId);
        } catch (Throwable t) {
            logOnce("clear planner player state", t);
        }
    }

    public static void tickBigAmountSync(net.minecraft.server.MinecraftServer server) {
        if (!isAvailable()) {
            return;
        }
        try {
            GalaxyBigAmountSync.tick(server);
        } catch (Throwable t) {
            logOnce("tick big amount sync", t);
        }
    }

    public static void clearBigAmountSync() {
        if (!isAvailable()) {
            return;
        }
        try {
            GalaxyBigAmountSync.clearAll();
            GalaxyBigAmountClientCache.clear();
        } catch (Throwable t) {
            logOnce("clear big amount sync", t);
        }
    }

    public static void clearCreativeSupply() {
        if (isAvailable()) {
            VoidPhaseCell.clearCatalog();
        }
    }

    /** 这个物品是不是量子缠绕奇点（用来绑定网络）。 */
    public static boolean isEntangledSingularity(ItemStack stack) {
        if (!isAvailable() || stack.isEmpty()) {
            return false;
        }
        try {
            return Ae2Terminal.isEntangledSingularity(stack);
        } catch (Throwable t) {
            logOnce("check singularity", t);
            return false;
        }
    }

    /** 读奇点里存的网络频率，0 表示无效。 */
    public static long getSingularityFrequency(ItemStack stack) {
        if (!isAvailable() || stack.isEmpty()) {
            return 0L;
        }
        try {
            return Ae2Terminal.getFrequency(stack);
        } catch (Throwable t) {
            logOnce("read singularity frequency", t);
            return 0L;
        }
    }

    /** 是否是合成样板（而非处理样板）。 */
    public static boolean isCraftingPattern(ItemStack stack) {
        if (!isAvailable() || stack.isEmpty()) {
            return false;
        }
        try {
            return stack.is(appeng.core.definitions.AEItems.CRAFTING_PATTERN.get());
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isEncodedPattern(ItemStack stack) {
        if (!isAvailable() || stack.isEmpty()) {
            return false;
        }
        try {
            return appeng.api.crafting.PatternDetailsHelper.isEncodedPattern(stack);
        } catch (Throwable t) {
            logOnce("check encoded pattern", t);
            return false;
        }
    }

    /** 打开轮椅的合成终端。 */
    public static boolean tryOpenTerminal(Player player, WheelchairEntity wheelchair) {
        if (!isAvailable()) {
            return false;
        }
        try {
            return Ae2Terminal.open(player, wheelchair);
        } catch (Throwable t) {
            logOnce("open terminal", t);
            return false;
        }
    }

    /**
     * 轮椅的样板仓变化后，通知附近的"轮椅合成核心"重新扫描。
     * 不调这个，AE2 的合成服务会一直用旧缓存，表现为"只改轮椅上的样板不生效"。
     */
    public static void refreshNearbyCores(net.minecraft.world.entity.Entity entity) {
        if (!isAvailable()) {
            return;
        }
        try {
            Ae2Terminal.refreshNearbyCores(entity);
        } catch (Throwable t) {
            logOnce("refresh nearby cores", t);
        }
    }
    /** 每 tick 维护轮椅自己的网格节点（服务端）。 */
    public static void tickGridNode(WheelchairEntity wheelchair) {
        if (!isAvailable()) {
            return;
        }
        try {
            Ae2Terminal.tickGridNode(wheelchair);
        } catch (Throwable t) {
            logOnce("tick grid node", t);
        }
    }

    /** 实体移除时销毁网格节点，别在网络里留幽灵。 */
    public static void removeGridNode(WheelchairEntity wheelchair) {
        if (!isAvailable()) {
            return;
        }
        try {
            Ae2Terminal.removeGridNode(wheelchair);
        } catch (Throwable t) {
            logOnce("remove grid node", t);
        }
    }
    /** 注册 AE2 相关的方块能力（例如全息矩阵核心的网格节点宿主）。 */
    public static void registerCapabilities(IEventBus modEventBus) {
        if (!isAvailable()) {
            return;
        }
        try {
            HolographicCoreAeNode.registerCapabilities(modEventBus);
            PrismAeNode.registerCapabilities(modEventBus);
        } catch (Throwable t) {
            logOnce("register AE2 capabilities", t);
        }
    }

    public static com.dianzhong.lunyi.block.PrismCharge.Network prismNetwork(
            com.dianzhong.lunyi.block.PrismCoreBlock.Core core) {
        return isAvailable() ? new PrismAeNode(core) : null;
    }

    /** 为全息矩阵核心创建 AE2 网格节点桥对象（未装 AE2 时返回 null）。 */
    @org.jetbrains.annotations.Nullable
    public static Object createHolographicCoreNode(com.dianzhong.lunyi.block.HolographicCoreBlock.Core core) {
        if (!isAvailable()) {
            return null;
        }
        try {
            return new HolographicCoreAeNode(core);
        } catch (Throwable t) {
            logOnce("create holographic core AE2 node", t);
            return null;
        }
    }

    public static void scheduleHolographicCoreNodeInit(@org.jetbrains.annotations.Nullable Object bridge) {
        if (!isAvailable() || bridge == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.scheduleInit();
            }
        } catch (Throwable t) {
            logOnce("schedule holographic core AE2 node init", t);
        }
    }

    public static void destroyHolographicCoreNode(@org.jetbrains.annotations.Nullable Object bridge) {
        if (!isAvailable() || bridge == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.destroy();
            }
        } catch (Throwable t) {
            logOnce("destroy holographic core AE2 node", t);
        }
    }

    public static void breakHolographicCoreSplitJobs(@org.jetbrains.annotations.Nullable Object bridge) {
        if (!isAvailable() || bridge == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.breakSplitJobs();
            }
        } catch (Throwable t) {
            logOnce("break holographic core split crafting jobs", t);
        }
    }

    public static void onHolographicCoreIntegratedChanged(@org.jetbrains.annotations.Nullable Object bridge,
                                                          boolean integrated) {
        if (!isAvailable() || bridge == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.onIntegratedChanged(integrated);
            }
        } catch (Throwable t) {
            logOnce("sync holographic core AE2 formation state", t);
        }
    }

    public static void requestAstralPatternsUpdate(@org.jetbrains.annotations.Nullable Object bridge) {
        if (!isAvailable() || bridge == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.requestPatternsUpdate();
            }
        } catch (Throwable t) {
            logOnce("refresh astral pattern provider", t);
        }
    }

    public static void setHolographicCoreOwner(@org.jetbrains.annotations.Nullable Object bridge, Player player) {
        if (!isAvailable() || bridge == null || player == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.setOwner(player);
            }
        } catch (Throwable t) {
            logOnce("set holographic core AE2 owner", t);
        }
    }

    public static void saveHolographicCoreNode(@org.jetbrains.annotations.Nullable Object bridge,
                                               net.minecraft.nbt.CompoundTag tag) {
        saveHolographicCoreNode(bridge, tag, null);
    }

    public static void saveHolographicCoreNode(@org.jetbrains.annotations.Nullable Object bridge,
                                               net.minecraft.nbt.CompoundTag tag,
                                               @org.jetbrains.annotations.Nullable net.minecraft.core.HolderLookup.Provider registries) {
        if (!isAvailable() || bridge == null || tag == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.saveToNbt(tag, registries);
            }
        } catch (Throwable t) {
            logOnce("save holographic core AE2 node", t);
        }
    }

    public static void loadHolographicCoreNode(@org.jetbrains.annotations.Nullable Object bridge,
                                               net.minecraft.nbt.CompoundTag tag) {
        if (!isAvailable() || bridge == null || tag == null) {
            return;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                node.loadFromNbt(tag);
            }
        } catch (Throwable t) {
            logOnce("load holographic core AE2 node", t);
        }
    }

    public static HolographicCoreNetworkSnapshot snapshotHolographicCore(@org.jetbrains.annotations.Nullable Object bridge) {
        if (!isAvailable()) {
            return HolographicCoreNetworkSnapshot.ae2Unavailable();
        }
        if (bridge == null) {
            return HolographicCoreNetworkSnapshot.disconnected();
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                return node.snapshot();
            }
        } catch (Throwable t) {
            logOnce("snapshot holographic core AE2 network", t);
        }
        return HolographicCoreNetworkSnapshot.disconnected();
    }

    /** 为星渊仪投影中枢创建内部 AE2 网络广播桥（未装 AE2 时返回 null）。 */
    @org.jetbrains.annotations.Nullable
    public static Object createAstralGlobeBridge(com.dianzhong.lunyi.block.AstralProjectorBlock.Projector projector) {
        if (!isAvailable()) {
            return null;
        }
        try {
            return new AstralGlobeAeBridge(projector);
        } catch (Throwable t) {
            logOnce("create astral globe AE2 bridge", t);
            return null;
        }
    }

    /** 多方块成型后，将星渊仪内所有全息矩阵核心同步到同一张 AE2 网络。 */
    public static void syncAstralGlobeNetwork(@org.jetbrains.annotations.Nullable Object bridge,
                                              net.minecraft.world.level.Level level,
                                              java.util.List<net.minecraft.core.BlockPos> corePositions) {
        if (!isAvailable() || bridge == null || level == null) {
            return;
        }
        try {
            if (bridge instanceof AstralGlobeAeBridge aeBridge) {
                aeBridge.sync(level, corePositions);
            }
        } catch (Throwable t) {
            logOnce("sync astral globe AE2 network", t);
        }
    }

    /** 多方块解体、移除或区块卸载时，断开星渊仪内部的 AE2 虚拟广播连线。 */
    public static void disconnectAstralGlobeNetwork(@org.jetbrains.annotations.Nullable Object bridge) {
        if (!isAvailable() || bridge == null) {
            return;
        }
        try {
            if (bridge instanceof AstralGlobeAeBridge aeBridge) {
                aeBridge.disconnectAll();
            }
        } catch (Throwable t) {
            logOnce("disconnect astral globe AE2 network", t);
        }
    }

    /** 判断该全息矩阵核心当前是否已成型、联网且供电在线。 */
    public static boolean isHolographicCoreOnline(@org.jetbrains.annotations.Nullable Object bridge) {
        if (!isAvailable() || bridge == null) {
            return false;
        }
        try {
            return bridge instanceof HolographicCoreAeNode node && node.isOnlineAndPowered();
        } catch (Throwable t) {
            logOnce("check holographic core online", t);
            return false;
        }
    }

    /** 将物品写入全息矩阵核心接入的 ME 网络，返回实际存入数量。 */
    public static long insertItemToCoreNetwork(@org.jetbrains.annotations.Nullable Object bridge,
                                               ItemStack template,
                                               long amount) {
        return insertItemToCoreNetwork(bridge, template, amount, false);
    }

    /** 将物品写入或模拟写入全息矩阵核心接入的 ME 网络，返回存入数量。 */
    public static long insertItemToCoreNetwork(@org.jetbrains.annotations.Nullable Object bridge,
                                               ItemStack template,
                                               long amount,
                                               boolean simulate) {
        if (!isAvailable() || bridge == null || template.isEmpty() || amount <= 0L) {
            return 0L;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                return node.insertItemToNetwork(template, amount, simulate);
            }
        } catch (Throwable t) {
            logOnce("insert item to holographic core AE2 network", t);
        }
        return 0L;
    }

    /** 将流体写入全息矩阵核心接入的 ME 网络，返回实际存入数量（mB）。 */
    public static long insertFluidToCoreNetwork(@org.jetbrains.annotations.Nullable Object bridge,
                                                net.neoforged.neoforge.fluids.FluidStack template,
                                                long amount) {
        if (!isAvailable() || bridge == null || template == null || template.isEmpty() || amount <= 0L) {
            return 0L;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                return node.insertFluidToNetwork(template, amount);
            }
        } catch (Throwable t) {
            logOnce("insert fluid to holographic core AE2 network", t);
        }
        return 0L;
    }

    /** 从全息矩阵核心接入的 ME 网络提取指定物品（用于研究材料与空笼子）。 */
    public static long extractItemFromCoreNetwork(@org.jetbrains.annotations.Nullable Object bridge,
                                                  net.minecraft.world.item.Item item,
                                                  long amount) {
        if (!isAvailable() || bridge == null || item == null || amount <= 0L) {
            return 0L;
        }
        try {
            if (bridge instanceof HolographicCoreAeNode node) {
                return node.extractItemFromNetwork(item, amount);
            }
        } catch (Throwable t) {
            logOnce("extract item from holographic core AE2 network", t);
        }
        return 0L;
    }

    /** 一键扫描并校验网络中所有样板容器，把通过校验且不重复的样板迁入星渊仪样板仓。 */
    public static MigrationResult migrateAstralPatterns(net.minecraft.world.level.Level level,
                                                        com.dianzhong.lunyi.block.HolographicCoreBlock.Core core,
                                                        com.dianzhong.lunyi.block.AstralProjectorBlock.Projector projector) {
        if (!isAvailable() || level == null || core == null || projector == null) {
            return new MigrationResult(false, 0, 0, 0, 0);
        }
        try {
            return AstralPatternMigrator.migrate(level, core, projector);
        } catch (Throwable t) {
            logOnce("migrate astral network patterns", t);
            return new MigrationResult(false, 0, 0, 0, 0);
        }
    }

    /** 研究解锁或配方条件变化后刷新严格样板校验缓存。 */
    public static void invalidateRecipeValidation() {
        if (!isAvailable()) {
            return;
        }
        try {
            com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.recipesReloaded();
        } catch (Throwable t) {
            logOnce("invalidate recipe validation cache", t);
        }
    }

    /** 解析编码样板的规范化去重指纹（不依赖配方严格校验）；不可用或无法解码返回 null。 */
    @org.jetbrains.annotations.Nullable
    public static String patternSignature(@org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level,
                                          ItemStack stack) {
        if (!isAvailable() || level == null || stack == null || stack.isEmpty()) {
            return null;
        }
        try {
            return AstralPatternMigrator.patternSignature(level, stack);
        } catch (Throwable t) {
            logOnce("compute pattern signature", t);
            return null;
        }
    }

    /** 收集样板列表中所有已存在样板的规范化指纹集合。 */
    public static java.util.Set<String> collectPatternSignatures(
            @org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level,
            java.util.List<ItemStack> existingPatterns) {
        if (!isAvailable() || level == null || existingPatterns == null) {
            return new java.util.HashSet<>();
        }
        try {
            return AstralPatternMigrator.collectSignatures(level, existingPatterns);
        } catch (Throwable t) {
            logOnce("collect pattern signatures", t);
            return new java.util.HashSet<>();
        }
    }

    /** 判断候选样板是否已存在于目标样板列表中（支持配方指纹与物品组件回退校验）。 */
    public static boolean containsDuplicatePattern(
            @org.jetbrains.annotations.Nullable net.minecraft.world.level.Level level,
            java.util.List<ItemStack> existingPatterns,
            ItemStack candidate,
            int ignoreSlot) {
        if (existingPatterns == null || candidate == null || candidate.isEmpty()) {
            return false;
        }
        if (isAvailable()) {
            try {
                return AstralPatternMigrator.containsDuplicatePattern(level, existingPatterns, candidate, ignoreSlot);
            } catch (Throwable t) {
                logOnce("check duplicate pattern", t);
            }
        }
        for (int i = 0; i < existingPatterns.size(); i++) {
            if (i == ignoreSlot) continue;
            ItemStack existing = existingPatterns.get(i);
            if (existing != null && !existing.isEmpty() && ItemStack.isSameItemSameComponents(existing, candidate)) {
                return true;
            }
        }
        return false;
    }

    /** 校验样板是否通过严格/多方块配方验证并返回去重指纹（不通过返回 null）。 */
    @org.jetbrains.annotations.Nullable
    public static String validateAstralPattern(net.minecraft.world.level.Level level, ItemStack stack) {
        if (!isAvailable() || level == null || stack.isEmpty()) {
            return null;
        }
        try {
            return AstralPatternMigrator.validateAndFingerprint(level, stack);
        } catch (Throwable t) {
            logOnce("validate astral pattern", t);
            return null;
        }
    }

    /** 构造样板的可搜索文本（输出名 + 输出ID + 输入名 + 输入ID）。 */
    public static String patternSearchText(net.minecraft.world.level.Level level, ItemStack stack) {
        if (!isAvailable()) {
            return stack.getHoverName().getString().toLowerCase(java.util.Locale.ROOT);
        }
        try {
            return AstralPatternMigrator.searchableText(level, stack);
        } catch (Throwable t) {
            logOnce("extract pattern search text", t);
            return stack.getHoverName().getString().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public record MigrationResult(
            boolean networkConnected,
            int migrated,
            int skippedDuplicate,
            int skippedInvalid,
            int scannedContainers) {}

    /** 全息矩阵核心的 AE2 网络实时状态快照（不依赖任何 AE2 类型，供菜单与界面安全使用）。 */
    public record HolographicCoreNetworkSnapshot(
            int status,
            int connectedSidesMask,
            int connectionCount,
            int gridNodeCount,
            int energyPercent,
            int cpuCount) {
        public static final int STATUS_AE2_UNAVAILABLE = 0;
        public static final int STATUS_DISCONNECTED = 1;
        public static final int STATUS_BOOTING = 2;
        public static final int STATUS_NO_POWER = 3;
        public static final int STATUS_ONLINE = 4;
        public static final int STATUS_UNFORMED = 5;

        public static HolographicCoreNetworkSnapshot ae2Unavailable() {
            return new HolographicCoreNetworkSnapshot(STATUS_AE2_UNAVAILABLE, 0, 0, 0, -1, 0);
        }

        public static HolographicCoreNetworkSnapshot disconnected() {
            return new HolographicCoreNetworkSnapshot(STATUS_DISCONNECTED, 0, 0, 0, -1, 0);
        }

        public static HolographicCoreNetworkSnapshot unformed() {
            return new HolographicCoreNetworkSnapshot(STATUS_UNFORMED, 0, 0, 0, -1, 0);
        }
    }

    /** 注册菜单类型，必须在 mod 构造阶段调用（要赶在注册事件之前）。 */
    public static void registerMenuType(IEventBus modEventBus) {
        if (!isAvailable()) {
            return;
        }
        try {
            Ae2Terminal.registerMenuType(modEventBus);
        } catch (Throwable t) {
            logOnce("register menu type", t);
        }
    }

    /** 注册菜单定位器，必须在 mod 初始化时调用一次（两端都要）。 */
    public static void registerLocators() {
        if (!isAvailable()) {
            return;
        }
        try {
            Ae2Terminal.registerLocator();
        } catch (Throwable t) {
            logOnce("register menu locator", t);
        }
        try {
            Ae2ScepterLink.registerGridLinkable();
        } catch (Throwable t) {
            logOnce("register scepter grid linkable", t);
        }
    }

    @org.jetbrains.annotations.Nullable
    public static com.dianzhong.lunyi.item.BuilderMaterials.Stock builderStock(
            net.minecraft.server.level.ServerPlayer player, net.minecraft.core.GlobalPos link) {
        if (!isAvailable()) return null;
        try {
            return Ae2ScepterLink.builderStock(player,link);
        } catch (RuntimeException | LinkageError ex) {
            logOnce("connect builder storage", ex);
            return null;
        }
    }

    /** 将权杖或搭建器绑定到 AE2 无线访问点。 */
    public static boolean tryBindWirelessAccessPoint(net.minecraft.world.level.Level level,
                                                     net.minecraft.core.BlockPos pos,
                                                     ItemStack scepter) {
        if (!isAvailable() || scepter.isEmpty()) {
            return false;
        }
        try {
            return Ae2ScepterLink.tryBindBlock(level, pos, scepter);
        } catch (Throwable t) {
            logOnce("bind wireless access point", t);
            return false;
        }
    }

    /** 将掉落物跨维度无线写入「世界权柄」绑定的 AE2 网络，返回成功存入数量。 */
    public static int insertToLinkedNetwork(net.minecraft.server.level.ServerPlayer player,
                                            ItemStack scepter,
                                            ItemStack drop) {
        if (!isAvailable() || player == null || scepter.isEmpty() || drop.isEmpty()) {
            return 0;
        }
        try {
            return Ae2ScepterLink.insertToLinkedNetwork(player, scepter, drop);
        } catch (Throwable t) {
            logOnce("insert drop to AE2 network", t);
            return 0;
        }
    }

    /** 将聚合运算后的大批量掉落物跨维度写入已绑定的 AE2 网络，返回成功存入数量。 */
    public static long insertToLinkedNetworkLong(net.minecraft.server.level.ServerPlayer player,
                                                 ItemStack scepter,
                                                 ItemStack template,
                                                 long amount) {
        if (!isAvailable() || player == null || scepter.isEmpty() || template.isEmpty() || amount <= 0L) {
            return 0L;
        }
        try {
            return Ae2ScepterLink.insertToLinkedNetworkLong(player, scepter, template, amount);
        } catch (Throwable t) {
            logOnce("batch insert drops to AE2 network", t);
            return 0L;
        }
    }

    /** 原子化批量从「世界权柄」绑定的 AE2 终端扣除物品（用于破坏权能回溯挖掘）。 */
    public record ItemRequirement(ItemStack template, long amount) {}

    public record LinkedExtractResult(
            int status,
            @org.jetbrains.annotations.Nullable ItemStack missingItem,
            long missingAmount) {
        public static final int OK = 0;
        public static final int UNBOUND = 1;
        public static final int OFFLINE = 2;
        public static final int INSUFFICIENT = 3;

        public static LinkedExtractResult success() { return new LinkedExtractResult(OK, null, 0L); }
        public static LinkedExtractResult unbound() { return new LinkedExtractResult(UNBOUND, null, 0L); }
        public static LinkedExtractResult offline() { return new LinkedExtractResult(OFFLINE, null, 0L); }
        public static LinkedExtractResult insufficient(ItemStack item, long missing) {
            return new LinkedExtractResult(INSUFFICIENT, item, missing);
        }
        public boolean ok() { return status == OK; }
    }

    public static LinkedExtractResult extractBatchFromLinkedNetwork(
            net.minecraft.server.level.ServerPlayer player,
            ItemStack scepter,
            java.util.List<ItemRequirement> requirements) {
        if (!isAvailable() || player == null || scepter.isEmpty()) {
            return LinkedExtractResult.offline();
        }
        try {
            return Ae2ScepterLink.extractBatchFromLinkedNetwork(player, scepter, requirements);
        } catch (Throwable t) {
            logOnce("batch extract items from AE2 network", t);
            return LinkedExtractResult.offline();
        }
    }

    /** 「世界权柄」手动 Shift+右键远程连接 AE2 方块的结果枚举（无 AE2 类型依赖）。 */
    public enum ManualConnectResult {
        CONNECTED,
        ALREADY_CONNECTED,
        NOT_AE_BLOCK,
        LINK_OFFLINE,
        CONTROLLER_CONFLICT,
        SELF_LINK,
        AE2_UNAVAILABLE
    }

    /** 注册 AE2 无线远程连接的事件监听器（仅在安装 AE2 时注册）。 */
    public static void registerEventHandlers(IEventBus forgeBus) {
        if (!isAvailable() || forgeBus == null) {
            return;
        }
        try {
            ScepterAeWirelessLinks.registerEvents(forgeBus);
        } catch (Throwable t) {
            logOnce("register scepter AE wireless link events", t);
        }
    }

    /** 服务器停止时清理「世界权柄」AE 远程连线的运行时状态。 */
    public static void clearWirelessLinks() {
        if (!isAvailable()) {
            return;
        }
        try {
            ScepterAeWirelessLinks.clearAll();
        } catch (Throwable t) {
            logOnce("clear scepter AE wireless links", t);
        }
    }

    /** 判断物品是否为 AE2 线缆部件（如输入/输出总线、终端、样板供应器面板等）。 */
    public static boolean isAePartItem(ItemStack stack) {
        if (!isAvailable() || stack.isEmpty()) {
            return false;
        }
        try {
            return ScepterAeWirelessLinks.isAePartItem(stack);
        } catch (Throwable t) {
            logOnce("check AE2 part item", t);
            return false;
        }
    }

    /** 将玩家新放置的方块排入「世界权柄」AE2 自动远程连接队列（无视频道限制）。 */
    public static void queueAutoConnectBlock(net.minecraft.server.level.ServerPlayer player,
                                             net.minecraft.server.level.ServerLevel level,
                                             net.minecraft.core.BlockPos pos,
                                             net.minecraft.core.GlobalPos accessPoint) {
        if (!isAvailable() || player == null || level == null || pos == null || accessPoint == null) {
            return;
        }
        try {
            ScepterAeWirelessLinks.queueAutoConnect(player, level, pos, accessPoint);
        } catch (Throwable t) {
            logOnce("queue auto connect AE2 block", t);
        }
    }

    /** 批量/静默将方块排入「世界权柄」AE2 自动远程连接队列（用于创世模式空间释放、结构召唤、破坏回溯等）。 */
    public static void queueAutoConnectBlockSilent(net.minecraft.server.level.ServerLevel level,
                                                   net.minecraft.core.BlockPos pos,
                                                   net.minecraft.core.GlobalPos accessPoint) {
        if (!isAvailable() || level == null || pos == null || accessPoint == null) {
            return;
        }
        try {
            ScepterAeWirelessLinks.queueAutoConnect(null, level, pos, accessPoint);
        } catch (Throwable t) {
            logOnce("queue silent auto connect AE2 block", t);
        }
    }

    /** 清理指定坐标的世界权柄 AE2 无线连线（用于空间权能收纳、破坏权能挖掘等直接改区块操作）。 */
    public static void removeWirelessLink(net.minecraft.server.level.ServerLevel level,
                                          net.minecraft.core.BlockPos pos) {
        if (!isAvailable() || level == null || pos == null) {
            return;
        }
        try {
            ScepterAeWirelessLinks.removeLinkAt(level, pos);
        } catch (Throwable t) {
            logOnce("remove scepter AE wireless link", t);
        }
    }

    /** 判断目标方块是否为支持 AE2 网络的方块/线缆宿主（无 AE2 时返回 false）。 */
    public static boolean isPotentialAeBlock(net.minecraft.world.level.Level level,
                                             net.minecraft.core.BlockPos pos) {
        if (!isAvailable() || level == null || pos == null) {
            return false;
        }
        try {
            return ScepterAeWirelessLinks.isPotentialAeHost(level, pos);
        } catch (Throwable t) {
            logOnce("check AE2 host block", t);
            return false;
        }
    }

    /** 工具模式下潜行右键手动将指向方块远程连接至 AE2 网络（无论自动连接开关如何，均无视频道限制）。 */
    public static ManualConnectResult manualConnectBlock(net.minecraft.server.level.ServerPlayer player,
                                                         net.minecraft.server.level.ServerLevel level,
                                                         net.minecraft.core.BlockPos pos,
                                                         @org.jetbrains.annotations.Nullable net.minecraft.core.Direction face,
                                                         net.minecraft.core.GlobalPos accessPoint) {
        if (!isAvailable()) {
            return ManualConnectResult.AE2_UNAVAILABLE;
        }
        if (player == null || level == null || pos == null || accessPoint == null) {
            return ManualConnectResult.NOT_AE_BLOCK;
        }
        try {
            return ScepterAeWirelessLinks.manualConnect(player, level, pos, face, accessPoint);
        } catch (Throwable t) {
            logOnce("manual connect AE2 block", t);
            return ManualConnectResult.NOT_AE_BLOCK;
        }
    }

    private static boolean logged;

    private static void logOnce(String action, Throwable t) {
        if (!logged) {
            logged = true;
            ae2lunyi.LOGGER.error("AE2 integration failed to {}", action, t);
        }
    }
}
