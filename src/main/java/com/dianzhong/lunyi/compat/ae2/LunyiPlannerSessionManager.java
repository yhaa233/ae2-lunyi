package com.dianzhong.lunyi.compat.ae2;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.MEStorage;
import appeng.helpers.ICraftingGridMenu;
import appeng.me.service.CraftingService;
import appeng.menu.AEBaseMenu;
import appeng.menu.locator.MenuHostLocator;
import appeng.menu.me.crafting.CraftAmountMenu;
import com.dianzhong.lunyi.Config;
import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.WheelchairCpuBlockEntity;
import com.dianzhong.lunyi.client.planner.QuantityExprParser;
import com.dianzhong.lunyi.compat.ae2.planner.*;
import com.dianzhong.lunyi.network.LunyiOrderResultPayload;
import com.dianzhong.lunyi.network.LunyiPlanSnapshotPayload;
import com.dianzhong.lunyi.network.MaxCraftableReplyPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 服务端轮椅规划器会话管理器（全程直连无上限 {@link HugeCount} + {@link CraftPlanner2#planHugeWithTree} + {@link CraftExecutor#submitPlannedHuge}）。
 */
public final class LunyiPlannerSessionManager {
    private static final AtomicLong NEXT_PLAN_ID = new AtomicLong(1L);
    private static final long SESSION_TTL_MS = 10 * 60 * 1000L;

    private static final ExecutorService PLANNER_POOL = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "Lunyi-Planner-Worker");
        t.setDaemon(true);
        return t;
    });

    private static final Map<UUID, PlanSession> SESSIONS = new ConcurrentHashMap<>();
    private static final Map<UUID, Future<?>> ACTIVE_TASKS = new ConcurrentHashMap<>();
    private static final Map<UUID, TerminalContext> CONTEXTS = new ConcurrentHashMap<>();
    private static final Map<UUID, PendingAutoCraftQueue> PENDING_AUTO_CRAFT_QUEUES = new ConcurrentHashMap<>();
    private static final ThreadLocal<Boolean> OPENING_DIRECT_AUTO_CRAFT = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private LunyiPlannerSessionManager() {}

    public record AutoCraftRequest(AEKey what, long amount) {}

    private record PendingAutoCraftQueue(int containerId, List<AutoCraftRequest> remaining) {}

    public record TerminalContext(
            IGrid grid,
            @Nullable MenuHostLocator locator,
            int sourceContainerId,
            long updatedAtMs
    ) {}

    public record PlanSession(
            long planId,
            UUID playerId,
            IGrid grid,
            AEKey targetKey,
            HugeCount requestedAmount,
            HugeCount netCraftAmount,
            HugeCraftPlan plan,
            CraftTreeSnapshot snapshot,
            PatternIndex patternIndex,
            StockReservePolicy reservePolicy,
            boolean pureLunyiExecutable,
            Map<String, ICraftingCPU> cpuLookup,
            List<AutoCraftRequest> remainingAutoCraft,
            long createdAtMs
    ) {}

    public static void clearAll() {
        ACTIVE_TASKS.values().forEach(f -> f.cancel(true));
        ACTIVE_TASKS.clear();
        SESSIONS.clear();
        CONTEXTS.clear();
        PENDING_AUTO_CRAFT_QUEUES.clear();
    }

    public static void clearPlayer(UUID playerId) {
        if (playerId == null) return;
        Future<?> f = ACTIVE_TASKS.remove(playerId);
        if (f != null) f.cancel(true);
        SESSIONS.remove(playerId);
        CONTEXTS.remove(playerId);
        PENDING_AUTO_CRAFT_QUEUES.remove(playerId);
    }

    public static void clearAutoCraftQueue(@Nullable UUID playerId) {
        if (playerId != null) {
            PENDING_AUTO_CRAFT_QUEUES.remove(playerId);
        }
    }

    public static boolean isOpeningDirectAutoCraft() {
        return Boolean.TRUE.equals(OPENING_DIRECT_AUTO_CRAFT.get());
    }

    public static List<AutoCraftRequest> normalizeAutoCraftList(
            @Nullable List<ICraftingGridMenu.AutoCraftEntry> toAutoCraft
    ) {
        if (toAutoCraft == null || toAutoCraft.isEmpty()) {
            return List.of();
        }
        List<AutoCraftRequest> normalized = new ArrayList<>(toAutoCraft.size());
        for (ICraftingGridMenu.AutoCraftEntry entry : toAutoCraft) {
            if (entry == null || entry.what() == null || entry.slots() == null || entry.slots().isEmpty()) {
                continue;
            }
            normalized.add(new AutoCraftRequest(entry.what(), Math.max(1L, entry.slots().size())));
        }
        return List.copyOf(normalized);
    }

    /**
     * 最高优先级接管 AE2 / JEI / AE2Utility / WCWT 的「填充物品补全下单」（{@code openWithCraftingList}）：
     * 当当前 ME 网络存在轮椅合成核心或已成型星渊仪时，不打开原版/ECO 的 {@code CraftConfirmMenu}，
     * 而是复用 {@code CraftAmountMenu} 作为安全返回原终端的子菜单宿主，并直接拉起轮椅规划器规划首项缺失材料，
     * 玩家确认下单后按顺序无缝推进后续补全项，全部完成后自动返回原合成终端。
     */
    public static boolean tryHandleAutoCraftList(
            @Nullable IActionHost host,
            @Nullable ServerPlayer player,
            @Nullable MenuHostLocator locator,
            @Nullable List<ICraftingGridMenu.AutoCraftEntry> toAutoCraft
    ) {
        if (host == null || player == null || locator == null) {
            return false;
        }
        IGridNode node = host.getActionableNode();
        IGrid grid = node != null && node.isActive() ? node.getGrid() : null;
        if (!hasPlannerTakeoverHost(grid)) {
            return false;
        }
        List<AutoCraftRequest> requests = normalizeAutoCraftList(toAutoCraft);
        if (requests.isEmpty()) {
            return false;
        }

        AutoCraftRequest first = requests.get(0);
        List<AutoCraftRequest> remaining = requests.size() > 1
                ? List.copyOf(requests.subList(1, requests.size()))
                : List.of();

        OPENING_DIRECT_AUTO_CRAFT.set(Boolean.TRUE);
        try {
            CraftAmountMenu.open(
                    player,
                    locator,
                    first.what(),
                    (int) Math.min(Math.max(1L, first.amount()), Integer.MAX_VALUE)
            );
        } finally {
            OPENING_DIRECT_AUTO_CRAFT.remove();
        }

        if (!(player.containerMenu instanceof CraftAmountMenu amountMenu)) {
            return false;
        }
        if (amountMenu instanceof LunyiCraftAmountMenu lunyiAmountMenu && !lunyiAmountMenu.ae2lunyi$isDirectAutoCraft()) {
            lunyiAmountMenu.ae2lunyi$setDirectAutoCraft(true);
            amountMenu.broadcastChanges();
        }

        CONTEXTS.put(player.getUUID(), new TerminalContext(
                grid, locator, amountMenu.containerId, System.currentTimeMillis()));
        updatePendingAutoCraftQueue(player.getUUID(), amountMenu.containerId, remaining);
        planAutoCraftEntry(player, grid, first, remaining);
        return true;
    }

    private static void updatePendingAutoCraftQueue(UUID playerId, int containerId, List<AutoCraftRequest> remaining) {
        if (remaining == null || remaining.isEmpty()) {
            PENDING_AUTO_CRAFT_QUEUES.remove(playerId);
        } else {
            PENDING_AUTO_CRAFT_QUEUES.put(playerId, new PendingAutoCraftQueue(containerId, List.copyOf(remaining)));
        }
    }

    private static void planAutoCraftEntry(
            ServerPlayer player,
            IGrid grid,
            AutoCraftRequest entry,
            List<AutoCraftRequest> remaining
    ) {
        handleRequestPlanInternal(
                player,
                grid,
                entry.what(),
                HugeCount.of(Math.max(1L, entry.amount())),
                false,
                true,
                StockReservePolicy.NONE,
                "auto",
                false,
                remaining
        );
    }

    public static @Nullable TerminalContext resolveContext(ServerPlayer player) {
        if (player == null) return null;
        if (player.containerMenu instanceof AEBaseMenu aeMenu) {
            IGrid grid = resolveGrid(aeMenu);
            if (grid != null) {
                TerminalContext ctx = new TerminalContext(
                        grid, aeMenu.getLocator(), aeMenu.containerId, System.currentTimeMillis());
                CONTEXTS.put(player.getUUID(), ctx);
                return ctx;
            }
        }
        TerminalContext cached = CONTEXTS.get(player.getUUID());
        if (cached != null && System.currentTimeMillis() - cached.updatedAtMs() <= SESSION_TTL_MS) {
            return cached;
        }
        return null;
    }

    /** 处理客户端「查询目标元数据与最大可造量」请求。 */
    public static void handleQueryMaxCraftable(
            ServerPlayer player,
            AEKey targetKey,
            StockReservePolicy reservePolicy
    ) {
        if (player == null || targetKey == null) return;
        TerminalContext ctx = resolveContext(player);
        if (ctx == null || ctx.grid() == null) {
            PacketDistributor.sendToPlayer(player, new MaxCraftableReplyPayload(
                    targetKey, HugeCount.ZERO, HugeCount.ZERO, false, 1L,
                    "未连接 ME 网络", "离线", false, "ERROR", "当前未连接到有效的 ME 网络。"));
            return;
        }
        IGrid grid = ctx.grid();
        if (!(grid.getCraftingService() instanceof CraftingService service)) {
            return;
        }
        Level level = player.serverLevel();
        MEStorage storage = grid.getStorageService().getInventory();
        IActionSource source = IActionSource.ofPlayer(player);

        MeInfiniteCellBridge.Session cellSession = MeInfiniteCellBridge.openSession(grid, storage, source);
        HugeCount currentStock = cellSession.queryHugeStock(targetKey);
        PatternIndex index = buildReachableIndex(grid, service, targetKey);
        String hostLabel = describeHost(grid);

        long yieldPerCraft = 1L;
        String validationCode = "OK";
        String validationNote = "配方已核验，支持无上限下单";
        String providerLoc = hostLabel;
        if (index != null && index.containsOutput(targetKey)) {
            var candidates = index.forOutput(targetKey);
            if (!candidates.isEmpty()) {
                PatternIndex.Candidate bestValid = null;
                String firstFailCode = null;
                String firstFailNote = null;
                for (PatternIndex.Candidate cand : candidates) {
                    if (cand.fromCore()) {
                        RecipeValidator.Check chk = RecipeValidator.check(level, cand.pattern());
                        if (chk == RecipeValidator.Check.OK) {
                            bestValid = cand;
                            break;
                        }
                        if (firstFailCode == null) {
                            firstFailCode = chk.name();
                            firstFailNote = PlannerDiagnostics.humanizeReason(chk.name());
                        }
                    } else if (!RecipeValidator.hasLockedResearchOutput(level, cand.pattern())) {
                        if (bestValid == null) {
                            bestValid = cand;
                        }
                    } else if (firstFailCode == null) {
                        firstFailCode = "FORGED";
                        firstFailNote = "该物品尚未解锁星渊仪研究门控";
                    }
                }
                PatternIndex.Candidate chosen = bestValid != null ? bestValid : candidates.get(0);
                yieldPerCraft = Math.max(1L, chosen.perCraftYield());
                if (bestValid != null) {
                    if (!bestValid.fromCore()) {
                        providerLoc = "外部机器样板供应器";
                        validationNote = "该物品由外部机器提供，下单时将自动交给 AE2 合成核心调度";
                    }
                } else if (firstFailCode != null) {
                    validationCode = firstFailCode;
                    validationNote = firstFailNote;
                    if (!chosen.fromCore()) {
                        providerLoc = "外部机器样板供应器";
                    }
                }
            }
        } else if (!service.getCraftingFor(targetKey).isEmpty()) {
            var firstPat = service.getCraftingFor(targetKey).iterator().next();
            if (!firstPat.getOutputs().isEmpty()) {
                yieldPerCraft = Math.max(1L, firstPat.getOutputs().getFirst().amount());
            }
            providerLoc = "外部机器样板供应器";
            validationNote = "该物品由外部机器提供，下单时将自动交给 AE2 合成核心调度";
        } else {
            validationCode = "UNKNOWN";
            validationNote = "网络中未找到该物品的编码样板";
        }

        final long finalYield = yieldPerCraft;
        final String finalCode = validationCode;
        final String finalNote = validationNote;
        final String finalProv = providerLoc;
        final boolean isInfiniteStock = currentStock == null;
        final HugeCount finiteStock = isInfiniteStock || currentStock.signum() <= 0 ? HugeCount.ZERO : currentStock;
        // 必须在服务端主线程预拍库存快照，避免异步规划线程触发 InfiniteStorageCell / 外部存储的主线程校验返回 0。
        Set<AEKey> probeKeys = index != null
                ? index.collectReachableKeys(targetKey, 8192)
                : Set.of(targetKey);
        final CraftPlanner2.HugeStockView snapshotStock = cellSession.snapshotHugeStock(probeKeys);
        final CraftPlanner2.HugeStockView wrappedStock = reservePolicy.wrapHuge(snapshotStock, targetKey);
        final MinecraftServer server = player.getServer();

        submitAsync(player.getUUID(), () -> {
            CraftPlanner2.MaxCraftableEstimate est = new CraftPlanner2.MaxCraftableEstimate(HugeCount.ZERO, false);
            if (index != null && index.containsOutput(targetKey)) {
                est = CraftPlanner2.estimateMaxCraftableHuge(
                        new GenericStack(targetKey, 1L), wrappedStock, index, level);
            }
            final CraftPlanner2.MaxCraftableEstimate finalEst = est;
            if (server != null) {
                server.execute(() -> {
                    if (player.hasDisconnected()) return;
                    PacketDistributor.sendToPlayer(player, new MaxCraftableReplyPayload(
                            targetKey, finiteStock, finalEst.amount(), finalEst.unlimited(), finalYield,
                            hostLabel, finalProv, isInfiniteStock, finalCode, finalNote));
                });
            }
        });
    }

    /** 处理客户端「发起无上限符号规划并生成合成树」请求。 */
    public static void handleRequestPlan(
            ServerPlayer player,
            AEKey targetKey,
            HugeCount requestedAmount,
            boolean restockMode,
            boolean craftLessOnMissing,
            StockReservePolicy reservePolicy,
            String enginePref,
            boolean autoStartIfReady
    ) {
        if (player == null || targetKey == null || requestedAmount == null || requestedAmount.signum() <= 0) {
            return;
        }
        TerminalContext ctx = resolveContext(player);
        if (ctx == null || ctx.grid() == null) {
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    false, false, "当前未连接到 ME 网络，请重新打开终端后再试。"));
            return;
        }
        IGrid grid = ctx.grid();
        List<AutoCraftRequest> remaining = List.of();
        PendingAutoCraftQueue pending = PENDING_AUTO_CRAFT_QUEUES.get(player.getUUID());
        if (pending != null && pending.containerId() == ctx.sourceContainerId()) {
            remaining = pending.remaining();
        } else if (pending != null) {
            PENDING_AUTO_CRAFT_QUEUES.remove(player.getUUID());
        }
        handleRequestPlanInternal(
                player, grid, targetKey, requestedAmount, restockMode,
                craftLessOnMissing, reservePolicy, enginePref, autoStartIfReady, remaining);
    }

    private static void handleRequestPlanInternal(
            ServerPlayer player,
            IGrid grid,
            AEKey targetKey,
            HugeCount requestedAmount,
            boolean restockMode,
            boolean craftLessOnMissing,
            StockReservePolicy reservePolicy,
            String enginePref,
            boolean autoStartIfReady,
            List<AutoCraftRequest> remainingAutoCraft
    ) {
        if (!(grid.getCraftingService() instanceof CraftingService service)) {
            return;
        }
        final List<AutoCraftRequest> safeRemaining = remainingAutoCraft == null
                ? List.of() : List.copyOf(remainingAutoCraft);
        Level level = player.serverLevel();
        MEStorage storage = grid.getStorageService().getInventory();
        IActionSource source = IActionSource.ofPlayer(player);
        MeInfiniteCellBridge.Session cellSession = MeInfiniteCellBridge.openSession(grid, storage, source);

        HugeCount currentStock = cellSession.queryHugeStock(targetKey);
        HugeCount netAmount = QuantityExprParser.computeNetAmount(requestedAmount, restockMode, currentStock);
        if (netAmount.signum() <= 0) {
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    true, true, "当前库存已达到或超过目标数量，无需额外合成。"));
            return;
        }

        PatternIndex effectiveIndex = buildReachableIndex(grid, service, targetKey);
        boolean targetHasCore = effectiveIndex != null && effectiveIndex.hasCoreOutput(targetKey);

        Map<String, ICraftingCPU> cpuMap = new LinkedHashMap<>();
        List<CraftTreeSnapshot.CpuOption> cpuOptions = collectCpuOptions(grid, service, cpuMap);
        String hostLabel = describeHost(grid);
        // 必须在服务端主线程预拍库存快照，确保银河之心及各整合包外部存储在异步规划线程中准确可读。
        Set<AEKey> probeKeys = effectiveIndex != null
                ? effectiveIndex.collectReachableKeys(targetKey, 8192)
                : Set.of(targetKey);
        CraftPlanner2.HugeStockView snapshotStock = cellSession.snapshotHugeStock(probeKeys);
        CraftPlanner2.HugeStockView wrappedStock = reservePolicy.wrapHuge(snapshotStock, targetKey);
        long planId = NEXT_PLAN_ID.getAndIncrement();
        MinecraftServer server = player.getServer();

        submitAsync(player.getUUID(), () -> {
            if (effectiveIndex == null || !effectiveIndex.containsOutput(targetKey)) {
                CraftTreeSnapshot emptySnap = new CraftTreeSnapshot(
                        planId, targetKey, requestedAmount, netAmount, HugeCount.ZERO, HugeCount.ONE,
                        1L, false, false, true, 0, hostLabel,
                        List.of(new CraftTreeSnapshot.TreeNode(0, targetKey, CraftTreeSnapshot.NodeStatus.ERROR,
                                netAmount, HugeCount.ZERO, HugeCount.ZERO, HugeCount.ZERO, netAmount,
                                HugeCount.ZERO, 1L, "外部机器 / 未知来源", "未找到可用样板", "UNKNOWN",
                                "当前网络中未找到该物品的编码样板，请确认已放入样板仓或样板供应器。")),
                        List.of(), List.of(), List.of(), cpuOptions);
                if (server != null) {
                    server.execute(() -> {
                        if (!player.hasDisconnected()) {
                            PacketDistributor.sendToPlayer(player, new LunyiPlanSnapshotPayload(emptySnap));
                        }
                    });
                }
                return;
            }

            GenericStack targetStack = new GenericStack(targetKey, Math.max(1L, netAmount.clampToLong()));
            CraftPlanner2.PlanHugeWithTreeResult res = CraftPlanner2.planHugeWithTree(
                    planId, targetStack, requestedAmount, netAmount, wrappedStock,
                    effectiveIndex, level, CraftPlanner2.DEFAULT_NODE_LIMIT,
                    !targetHasCore, hostLabel, cpuOptions);

            if (craftLessOnMissing && !res.plan().success()
                    && res.plan().errors().isEmpty()
                    && res.snapshot().maxCraftableEstimate().signum() > 0) {
                HugeCount reduced = res.snapshot().maxCraftableEstimate();
                GenericStack reducedStack = new GenericStack(targetKey, Math.max(1L, reduced.clampToLong()));
                res = CraftPlanner2.planHugeWithTree(
                        planId, reducedStack, requestedAmount, reduced, wrappedStock,
                        effectiveIndex, level, CraftPlanner2.DEFAULT_NODE_LIMIT,
                        !targetHasCore, hostLabel, cpuOptions);
            }

            final CraftPlanner2.PlanHugeWithTreeResult finalRes = res;
            boolean pureLunyi = !finalRes.plan().patternCrafts().isEmpty()
                    ? effectiveIndex.allFromCore(finalRes.plan().patternCrafts().keySet())
                    : targetHasCore;
            PlanSession session = new PlanSession(
                    planId, player.getUUID(), grid, targetKey, requestedAmount,
                    finalRes.snapshot().netCraftAmount(), finalRes.plan(), finalRes.snapshot(),
                    effectiveIndex, reservePolicy, pureLunyi, cpuMap, safeRemaining, System.currentTimeMillis());
            SESSIONS.put(player.getUUID(), session);

            if (server != null) {
                server.execute(() -> {
                    if (player.hasDisconnected()) return;
                    if (autoStartIfReady && finalRes.snapshot().readyToStart()) {
                        String chosenCpu = pickPreferredCpuId(cpuOptions, enginePref);
                        handleSubmitPlan(player, planId, chosenCpu);
                        return;
                    }
                    PacketDistributor.sendToPlayer(player, new LunyiPlanSnapshotPayload(finalRes.snapshot()));
                });
            }
        });
    }

    /** 处理客户端「确认并开始合成」提交请求（在服务端主线程原子执行）。 */
    public static void handleSubmitPlan(ServerPlayer player, long planId, String selectedCpuId) {
        if (player == null) return;
        PlanSession session = SESSIONS.get(player.getUUID());
        if (session == null || session.planId() != planId) {
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    false, false, "当前规划方案已过期，请点击重新计算后再下单。"));
            return;
        }
        if (!session.plan().success()) {
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    false, false, "当前方案仍缺少材料或存在异常样板，无法直接下单。"));
            return;
        }

        IGrid grid = session.grid();
        if (grid == null || !(grid.getCraftingService() instanceof CraftingService service)) {
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    false, false, "ME 网络已离线，请检查供电与线缆连接。"));
            return;
        }

        ICraftingCPU targetCpu = session.cpuLookup().get(selectedCpuId);
        boolean wantAstral = "astral".equals(selectedCpuId) || targetCpu instanceof AstralCpu;
        boolean wantWheelchair = "wheelchair".equals(selectedCpuId) || targetCpu instanceof WheelchairCpu;
        boolean wantAuto = "auto".equals(selectedCpuId) || selectedCpuId == null || selectedCpuId.isBlank();

        boolean hasAstral = HolographicCoreAeNode.hasActiveAstralCore(grid);
        boolean hasWheelchair = Config.WHEELCHAIR_CPU_ENABLED.get()
                && (!grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty()
                || !grid.getMachines(WheelchairProvider.class).isEmpty());

        boolean useFastLocal = session.pureLunyiExecutable()
                && (wantAstral && hasAstral
                || wantWheelchair && hasWheelchair
                || (wantAuto && (hasAstral || hasWheelchair)));

        GenericStack outputStack = new GenericStack(
                session.targetKey(), Math.max(1L, session.netCraftAmount().clampToLong()));
        long planBytes = Math.max(1L, session.snapshot().estimatedBytes().clampToLong());

        if (useFastLocal) {
            boolean useAstral = wantAstral || (wantAuto && hasAstral);
            MEStorage storage = grid.getStorageService().getInventory();
            IActionSource source = IActionSource.ofPlayer(player);
            MeInfiniteCellBridge.Session freshSession = MeInfiniteCellBridge.openSession(grid, storage, source);
            SubmitOutcome outcome = CraftExecutor.submitPlannedHuge(
                    grid, outputStack, session.netCraftAmount(), planBytes, useAstral,
                    session.plan(), freshSession, null);
            if (outcome instanceof SubmitOutcome.Success) {
                String coreName = useAstral ? "星渊仪无限核" : "轮椅合成核心";
                finishSuccessfulSubmit(player, session, coreName);
                return;
            }
            if (outcome instanceof SubmitOutcome.MissingMaterials m) {
                PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                        false, false, "库存刚刚发生了变化，缺少 "
                        + m.item().getDisplayName().getString()
                        + " × " + QuantityExprParser.formatCompact(HugeCount.of(Math.max(1L, m.need() - m.have())))
                        + "，请重新规划。"));
                return;
            }
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    false, false, "核心暂时忙碌或状态异常，请稍后再试或更换执行核心。"));
            return;
        }

        // 回退至标准 AE2 CraftingService 提交路径（支持普通 AE2 CPU 与外部机器）
        if (!session.netCraftAmount().fitsUnsignedPositiveLong()) {
            String msg = session.pureLunyiExecutable()
                    ? "该订单数量超出普通 AE2 核心上限，请改选「星渊仪无限核」或「轮椅合成核心」执行。"
                    : "该订单包含外部样板供应器，单次下单数量不能超过 9.2E（请调小数量或将相关样板放入星渊仪/轮椅核心）。";
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(false, false, msg));
            return;
        }
        try {
            MEStorage storage = grid.getStorageService().getInventory();
            IActionSource source = IActionSource.ofPlayer(player);
            MeInfiniteCellBridge.Session freshSession = MeInfiniteCellBridge.openSession(grid, storage, source);
            CraftPlanner2.BigStockView wrappedBig = session.reservePolicy().wrap(freshSession::queryStock, session.targetKey());
            CraftPlan stdPlan = CraftPlanner2.plan(
                    outputStack, session.netCraftAmount().clampToLong(), wrappedBig,
                    session.patternIndex(), player.serverLevel(), CraftPlanner2.DEFAULT_NODE_LIMIT);
            if (!stdPlan.success()) {
                PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                        false, false, "库存刚刚发生了变化，请重新规划后再下单。"));
                return;
            }
            ICraftingPlan ae2Plan = LunyiAe2PlannerBridge.toAe2Plan(stdPlan, false);
            ICraftingSubmitResult result = service.submitJob(
                    ae2Plan, null, targetCpu, true, source);
            if (result.successful()) {
                String cpuName = targetCpu != null && targetCpu.getName() != null
                        ? targetCpu.getName().getString() : "AE2 合成核心";
                finishSuccessfulSubmit(player, session, cpuName);
            } else {
                String reason = switch (result.errorCode()) {
                    case CPU_BUSY -> "选中的合成核心正在忙碌，请换一个空闲核心。";
                    case CPU_OFFLINE -> "选中的合成核心已离线，请检查网络连接。";
                    case CPU_TOO_SMALL -> "选中的合成核心内存不足，请换用更大容量核心或星渊仪。";
                    case NO_CPU_FOUND -> "网络中没有可用的空闲合成核心。";
                    case NO_SUITABLE_CPU_FOUND -> "没有满足本单容量要求的空闲合成核心。";
                    case MISSING_INGREDIENT -> "库存刚刚发生了变化，材料不足，请重新规划。";
                    default -> "下单未能提交，请重新规划后再试。";
                };
                PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(false, false, reason));
            }
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to submit Lunyi planner job via AE2 CraftingService", t);
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    false, false, "提交合成任务时发生异常，请尝试重新规划。"));
        }
    }

    private static void finishSuccessfulSubmit(ServerPlayer player, PlanSession session, String coreName) {
        SESSIONS.remove(player.getUUID());
        List<AutoCraftRequest> remaining = session.remainingAutoCraft();
        String summary = "已提交至「" + coreName + "」："
                + session.targetKey().getDisplayName().getString()
                + " × " + QuantityExprParser.formatCompact(session.netCraftAmount());
        if (remaining != null && !remaining.isEmpty()) {
            AutoCraftRequest next = remaining.get(0);
            List<AutoCraftRequest> rest = remaining.size() > 1
                    ? List.copyOf(remaining.subList(1, remaining.size()))
                    : List.of();
            int containerId = player.containerMenu != null ? player.containerMenu.containerId : -1;
            updatePendingAutoCraftQueue(player.getUUID(), containerId, rest);
            PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(
                    true, false, summary + "（继续补全剩余 " + remaining.size() + " 项）"));
            planAutoCraftEntry(player, session.grid(), next, rest);
            return;
        }
        PENDING_AUTO_CRAFT_QUEUES.remove(player.getUUID());
        PacketDistributor.sendToPlayer(player, new LunyiOrderResultPayload(true, true, summary));
    }

    private static List<CraftTreeSnapshot.CpuOption> collectCpuOptions(
            IGrid grid, CraftingService service, Map<String, ICraftingCPU> outMap) {
        List<CraftTreeSnapshot.CpuOption> list = new ArrayList<>();
        boolean hasAstral = HolographicCoreAeNode.hasActiveAstralCore(grid);
        boolean hasWheelchair = Config.WHEELCHAIR_CPU_ENABLED.get()
                && (!grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty()
                || !grid.getMachines(WheelchairProvider.class).isEmpty());

        if (hasAstral) {
            AstralCpu astral = AstralCpu.pool(grid).available();
            outMap.put("astral", astral);
            list.add(new CraftTreeSnapshot.CpuOption(
                    "astral", "星渊仪无限核", "astral", Long.MAX_VALUE, Integer.MAX_VALUE,
                    true, false, "无上限瞬间完成"));
        }
        if (hasWheelchair) {
            WheelchairCpu wc = WheelchairCpu.pool(grid).available();
            outMap.put("wheelchair", wc);
            list.add(new CraftTreeSnapshot.CpuOption(
                    "wheelchair", "轮椅合成核心", "wheelchair", Long.MAX_VALUE, Integer.MAX_VALUE,
                    true, false, "无上限极速直出"));
        }

        int idx = 1;
        for (ICraftingCPU cpu : service.getCpus()) {
            if (cpu instanceof AstralCpu || cpu instanceof WheelchairCpu) continue;
            if (cpu instanceof SplitCraftingJobs.Cluster child && child.ae2lunyi$isJob()) continue;
            String id = "cpu_" + idx;
            String name = cpu.getName() != null && !cpu.getName().getString().isBlank()
                    ? cpu.getName().getString()
                    : "AE2 合成核心 #" + idx;
            outMap.put(id, cpu);
            list.add(new CraftTreeSnapshot.CpuOption(
                    id, name, "vanilla", cpu.getAvailableStorage(), cpu.getCoProcessors(),
                    cpu.getAvailableStorage() == Long.MAX_VALUE, cpu.isBusy(),
                    cpu.isBusy() ? "运行中" : "常规机器调度"));
            idx++;
        }

        if (list.isEmpty()) {
            list.add(new CraftTreeSnapshot.CpuOption(
                    "auto", "自动分配可用核心", "auto", 0L, 0L, false, false, "需连接合成核心"));
        }
        return List.copyOf(list);
    }

    private static String pickPreferredCpuId(List<CraftTreeSnapshot.CpuOption> cpus, String enginePref) {
        if (cpus.isEmpty()) return "auto";
        if ("astral".equals(enginePref) || "wheelchair".equals(enginePref)) {
            for (var c : cpus) {
                if (enginePref.equals(c.kind()) && !c.busy()) return c.cpuId();
            }
        } else if ("vanilla".equals(enginePref)) {
            for (var c : cpus) {
                if ("vanilla".equals(c.kind()) && !c.busy()) return c.cpuId();
            }
        }
        for (var c : cpus) {
            if (!c.busy()) return c.cpuId();
        }
        return cpus.get(0).cpuId();
    }

    private static @Nullable PatternIndex buildReachableIndex(IGrid grid, CraftingService service, AEKey target) {
        return PatternIndex.fromGridAllReachable(grid, service, target);
    }

    private static String describeHost(IGrid grid) {
        if (HolographicCoreAeNode.hasActiveAstralCore(grid)) {
            return "星渊仪 · 在线";
        }
        if (!grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty()) {
            return "轮椅核心 · 在线";
        }
        if (!grid.getMachines(WheelchairProvider.class).isEmpty()) {
            return "随身轮椅 · 在线";
        }
        return "ME 网络 · 在线";
    }

    /**
     * 判断当前 ME 网络是否具备轮椅规划器下单页面接管条件：
     * 仅当网络中存在轮椅合成核心或已成型的星渊仪时接管，其余网络保留原版或其他模组的规划/下单页面。
     */
    public static boolean hasPlannerTakeoverHost(@Nullable IGrid grid) {
        if (grid == null) {
            return false;
        }
        if (HolographicCoreAeNode.hasActiveAstralCore(grid)) {
            return true;
        }
        return Config.wheelchairCpuEnabled() && !grid.getMachines(WheelchairCpuBlockEntity.class).isEmpty();
    }

    public static boolean hasPlannerTakeoverHost(@Nullable AEBaseMenu menu) {
        if (menu == null) {
            return false;
        }
        return hasPlannerTakeoverHost(resolveGrid(menu));
    }

    public static @Nullable IGrid resolveGrid(@Nullable AEBaseMenu menu) {
        if (menu == null) return null;
        if (menu instanceof appeng.menu.ISubMenu sub && sub.getHost() instanceof IActionHost host) {
            IGridNode node = host.getActionableNode();
            if (node != null && node.isActive()) {
                return node.getGrid();
            }
        }
        var src = menu.getActionSource();
        if (src != null) {
            IActionHost machine = src.machine().orElse(null);
            if (machine != null) {
                IGridNode node = machine.getActionableNode();
                if (node != null && node.isActive()) {
                    return node.getGrid();
                }
            }
        }
        return null;
    }

    private static void submitAsync(UUID playerId, Runnable task) {
        Future<?> prev = ACTIVE_TASKS.get(playerId);
        if (prev != null) prev.cancel(true);
        Future<?> next = PLANNER_POOL.submit(() -> {
            try {
                task.run();
            } catch (Throwable t) {
                ae2lunyi.LOGGER.debug("Lunyi planner async worker aborted/failed", t);
            }
        });
        ACTIVE_TASKS.put(playerId, next);
    }
}
