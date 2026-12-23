package com.dianzhong.lunyi;

import org.slf4j.Logger;

import com.dianzhong.lunyi.compat.CreatIdCompat;
import com.dianzhong.lunyi.entity.WheelchairEntity;
import com.dianzhong.lunyi.registry.ModBlocks;
import com.dianzhong.lunyi.registry.ModEntities;
import com.dianzhong.lunyi.registry.ModItems;
import com.dianzhong.lunyi.world.PrismRealm;
import com.mojang.logging.LogUtils;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.ModLoadingException;
import net.neoforged.fml.ModLoadingIssue;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

// The value here should match an entry in the META-INF/neoforge.mods.toml file
@Mod(ae2lunyi.MODID)
public class ae2lunyi {
    // Define mod id in a common place for everything to reference
    public static final String MODID = "ae2_lunyi";
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    // Create a Deferred Register to hold Blocks which will all be registered under the "ae2_lunyi" namespace
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MODID);
    // Create a Deferred Register to hold Items which will all be registered under the "ae2_lunyi" namespace
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MODID);
    // Create a Deferred Register to hold CreativeModeTabs which will all be registered under the "ae2_lunyi" namespace
    public static final DeferredRegister<CreativeModeTab> CREATIVE_MODE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MODID);

    // Creates a new Block with the id "ae2_lunyi:example_block", combining the namespace and path
    public static final DeferredBlock<Block> EXAMPLE_BLOCK = BLOCKS.registerSimpleBlock("example_block", BlockBehaviour.Properties.of().mapColor(MapColor.STONE));
    // Creates a new BlockItem with the id "ae2_lunyi:example_block", combining the namespace and path
    public static final DeferredItem<BlockItem> EXAMPLE_BLOCK_ITEM = ITEMS.registerSimpleBlockItem("example_block", EXAMPLE_BLOCK);

    // Creates a new food item with the id "ae2_lunyi:example_id", nutrition 1 and saturation 2
    public static final DeferredItem<Item> EXAMPLE_ITEM = ITEMS.registerSimpleItem("example_item", new Item.Properties().food(new FoodProperties.Builder()
            .alwaysEdible().nutrition(1).saturationModifier(2f).build()));

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> EXAMPLE_TAB = CREATIVE_MODE_TABS.register("example_tab", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.ae2_lunyi"))
            .withTabsBefore(CreativeModeTabs.COMBAT)
            .icon(() -> ModItems.WHEELCHAIR_SPAWN_EGG.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(ModItems.WHEELCHAIR_SPAWN_EGG.get());
                output.accept(ModBlocks.YHAA233_DOLL_ITEM.get());
                output.accept(ModBlocks.YHAA233_WHEELCHAIR_DOLL_ITEM.get());
                output.accept(ModBlocks.WHEELCHAIR_CPU_ITEM.get());
                output.accept(ModItems.MULTIBLOCK_BUILDER.get());
                output.accept(ModItems.PRISM_BUILDER.get());
                output.accept(ModItems.ARMILLARY_BUILDER.get());
                output.accept(ModItems.SPACE_FRAGMENT.get());
                output.accept(ModItems.MYSTERY_CORE.get());
                ModBlocks.MACHINE_PARTS.forEach(part -> output.accept(part.get()));
                PrismRealm.ITEMS.values().forEach(item -> output.accept(item.get()));
                output.accept(ModItems.YAORI.get());
                output.accept(ModItems.MUCHU.get());
                output.accept(ModItems.GOLDEN_SCEPTER.get());
                if (com.dianzhong.lunyi.compat.ae2.Ae2Compat.isAvailable()) {
                    output.accept(ModItems.INFINITE_STORAGE_CELL.get());
                    output.accept(ModItems.VOID_PHASE_O.get());
                }
            }).build());

    // The constructor for the mod class is the first code that is run when your mod is loaded.
    // FML will recognize some parameter types like IEventBus or ModContainer and pass them in automatically.
    public ae2lunyi(IEventBus modEventBus, ModContainer modContainer) {
        // 即使启动器跳过了 Mixin 插件，也不能在缺少前置时注册轮椅。
        if (!ModList.get().isLoaded(CreatIdCompat.MOD_ID)) {
            throw new ModLoadingException(ModLoadingIssue.error(CreatIdCompat.MISSING_MESSAGE)
                    .withAffectedMod(modContainer.getModInfo()));
        }

        // Register the commonSetup method for modloading
        // /ae2lunyi scan：扫描损坏物品
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.RegisterCommandsEvent event) ->
                        event.getDispatcher().register(
                                net.minecraft.commands.Commands.literal("ae2lunyi")
                                        .then(net.minecraft.commands.Commands.literal("prism")
                                                .executes(context -> com.dianzhong.lunyi.world.PrismTravel.command(context.getSource())))
                                        .then(net.minecraft.commands.Commands.literal("jei")
                                                .then(net.minecraft.commands.Commands.argument("item",
                                                                net.minecraft.commands.arguments.ResourceLocationArgument.id())
                                                        .executes(context -> {
                                                            var id = net.minecraft.commands.arguments.ResourceLocationArgument
                                                                    .getId(context, "item");
                                                            String key = id.toString();
                                                            if (com.dianzhong.lunyi.compat.jei.JeiFallback.isCached(key)) {
                                                                context.getSource().sendSuccess(() -> net.minecraft.network.chat.Component
                                                                        .literal("JEI 缓存结果: found=" + com.dianzhong.lunyi.compat.jei.JeiFallback.cachedFound(key)), false);
                                                            } else {
                                                                context.getSource().sendSuccess(() -> net.minecraft.network.chat.Component
                                                                        .literal("已向客户端查询 " + key + "，稍后再执行一次查看结果"), false);
                                                            }
                                                            if (context.getSource().getEntity() instanceof net.minecraft.server.level.ServerPlayer sp) {
                                                                com.dianzhong.lunyi.compat.jei.JeiFallback.debugQuery(key,
                                                                        new net.minecraft.world.item.ItemStack(
                                                                                net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id)));
                                                            }
                                                            return 1;
                                                        })))
                                        .then(net.minecraft.commands.Commands.literal("scan")
                                                .requires(source -> source.hasPermission(2))
                                                .executes(context -> {
                                                    if (context.getSource().getEntity()
                                                            instanceof net.minecraft.server.level.ServerPlayer player) {
                                                        return com.dianzhong.lunyi.compat.BadItemScanner.scan(player);
                                                    }
                                                    return 0;
                                                }))));

        // 服务器每 tick 把"已结束的合成"产物写入网络（见 PendingDeliveries），并推进破坏权能选区挖掘
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) -> {
                    com.dianzhong.lunyi.compat.ae2.PendingDeliveries.flush(
                            event.getServer().getTickCount(),
                            message -> LOGGER.warn("Wheelchair core: {}", message));
                    com.dianzhong.lunyi.item.DestructionExcavator.tick(event.getServer());
                    com.dianzhong.lunyi.item.TimeAuthorityManager.tick(event.getServer());
                    com.dianzhong.lunyi.network.AstralJeiRecipesPayload.tickPending(event.getServer());
                    com.dianzhong.lunyi.compat.ae2.Ae2Compat.tickBigAmountSync(event.getServer());
                });
        // 服务器关闭时清空待交付队列
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                net.neoforged.bus.api.EventPriority.LOWEST,
                (net.neoforged.neoforge.event.OnDatapackSyncEvent event) -> {
                    if (event.getPlayer() == null) {
                        com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator.recipesReloaded();
                        com.dianzhong.lunyi.compat.ae2.Ae2Compat.clearCreativeSupply();
                        com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge.clearCaches();
                        com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge.clearCaches();
                        com.dianzhong.lunyi.compat.seeds.GrowableSeedBridge.clearCaches();
                        com.dianzhong.lunyi.item.ScepterMobDrops.clearCache();
                        com.dianzhong.lunyi.compat.mobs.MobEggLootBridge.clearCache();
                        for (var core : com.dianzhong.lunyi.block.WheelchairCpuBlockEntity.activeCores()) {
                            appeng.api.networking.crafting.ICraftingProvider.requestUpdate(core.getMainNode());
                        }
                        for (var projector : com.dianzhong.lunyi.block.AstralProjectorBlock.Projector.activeProjectors()) {
                            projector.refreshAePatternProvider();
                        }
                        for (var chair : com.dianzhong.lunyi.entity.WheelchairEntity.activeWheelchairs()) {
                            com.dianzhong.lunyi.compat.ae2.Ae2Compat.refreshNearbyCores(chair);
                        }
                        com.dianzhong.lunyi.network.AstralJeiRecipesPayload.invalidateCache();
                        if (com.dianzhong.lunyi.compat.CreatIdCompat.usable()) {
                            var exported = com.dianzhong.lunyi.compat.CreatIdCompat.exportAll();
                            event.getRelevantPlayers().forEach(sp -> {
                                if (sp.getServer() != null
                                        && !sp.getServer().isSingleplayerOwner(sp.getGameProfile())) {
                                    com.dianzhong.lunyi.network.AstralJeiRecipesPayload.enqueueForPlayer(sp, exported);
                                }
                            });
                        }
                    }
                });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStoppingEvent event) -> {
                    com.dianzhong.lunyi.compat.ae2.PendingDeliveries.finishBeforeSave(message -> LOGGER.warn("Wheelchair core: {}", message));
                    com.dianzhong.lunyi.item.DestructionExcavator.finishBeforeSave(event.getServer());
                });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.server.ServerStoppedEvent event) -> {
                    com.dianzhong.lunyi.compat.ae2.PendingDeliveries.clear();
                    com.dianzhong.lunyi.compat.ae2.Ae2Compat.clearCreativeSupply();
                    com.dianzhong.lunyi.compat.ae2.Ae2Compat.clearWirelessLinks();
                    com.dianzhong.lunyi.compat.ae2.Ae2Compat.clearBigAmountSync();
                    com.dianzhong.lunyi.compat.ae2.Ae2Compat.clearPlannerSessions();
                    com.dianzhong.lunyi.compat.ae2.CraftExecutor.clearAll();
                    com.dianzhong.lunyi.item.DestructionExcavator.clearAll();
                    com.dianzhong.lunyi.item.TimeAuthorityManager.clearAll();
                    com.dianzhong.lunyi.network.AstralJeiRecipesPayload.clearServerState();
                    com.dianzhong.lunyi.compat.bees.ProductiveBeesHiveBridge.clearCaches();
                    com.dianzhong.lunyi.compat.crystal.CrystalCatalysisBridge.clearCaches();
                    com.dianzhong.lunyi.compat.seeds.GrowableSeedBridge.clearCaches();
                });

        // 玩家加入时修复历史上缺少 id 的生成蛋，避免一保存就崩
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                (net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) -> {
                    if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player) {
                        AuthorDollGiftData.giftIfFirstJoin(player);
                        com.dianzhong.lunyi.compat.EggRepair.repair(player);
                        com.dianzhong.lunyi.block.AstralResearchData.syncToPlayer(player);
                        com.dianzhong.lunyi.item.DestructionExcavator.syncUndoInfo(player);
                        // 每次进入游戏后，把之前没答案的 JEI 查询重发一次
                        com.dianzhong.lunyi.compat.jei.JeiFallback.reaskAll();
                        // 多人联机远程客户端同步星渊仪 JEI 配方列表（GZIP 压缩 + 按 tick 限速分片）
                        if (player.getServer() != null
                                && !player.getServer().isSingleplayerOwner(player.getGameProfile())
                                && com.dianzhong.lunyi.compat.CreatIdCompat.usable()) {
                            com.dianzhong.lunyi.network.AstralJeiRecipesPayload.enqueueForPlayer(
                                    player, com.dianzhong.lunyi.compat.CreatIdCompat.exportAll());
                        }
                    }
                });
        modEventBus.addListener(this::commonSetup);

        // 模组列表里的“配置”按钮 → 打开轮椅自己的设置界面
        if (net.neoforged.fml.loading.FMLEnvironment.dist == net.neoforged.api.distmarker.Dist.CLIENT) {
            com.dianzhong.lunyi.client.ClientSetup.registerConfigScreen(modContainer);
        }

        // Register the Deferred Register to the mod event bus so blocks get registered
        PrismRealm.register(modEventBus);
        com.dianzhong.lunyi.world.PrismImpactStructure.register(modEventBus);
        modEventBus.addListener(com.dianzhong.lunyi.block.PrismChunks::register);
        BLOCKS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so items get registered
        ITEMS.register(modEventBus);
        // Register the Deferred Register to the mod event bus so tabs get registered
        CREATIVE_MODE_TABS.register(modEventBus);
        // 轮椅实体类型与刷怪蛋
        ModEntities.ENTITY_TYPES.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        // 生物的属性必须在 mod 总线上补登记，否则生成时会崩
        modEventBus.addListener(this::registerEntityAttributes);
        // 装了 AE2 的话，注册我们自己的终端菜单类型、方块能力与无线远程连接事件（要赶在注册事件之前）
        com.dianzhong.lunyi.compat.ae2.Ae2Compat.registerMenuType(modEventBus);
        com.dianzhong.lunyi.compat.ae2.Ae2Compat.registerCapabilities(modEventBus);
        com.dianzhong.lunyi.compat.ae2.Ae2Compat.registerEventHandlers(NeoForge.EVENT_BUS);
        // 样板仓（普通容器界面，不依赖 AE2）
        com.dianzhong.lunyi.registry.ModMenus.MENUS.register(modEventBus);
        ModBlocks.BLOCKS.register(modEventBus);
        ModBlocks.BLOCK_ENTITIES.register(modEventBus);
        ModBlocks.ATTACHMENTS.register(modEventBus);
        com.dianzhong.lunyi.registry.ModRecipes.SERIALIZERS.register(modEventBus);

        // Register ourselves for server and other game events we are interested in.
        // Note that this is necessary if and only if we want *this* class (ae2lunyi) to respond directly to events.
        // Do not add this line if there are no @SubscribeEvent-annotated functions in this class, like onServerStarting() below.
        NeoForge.EVENT_BUS.register(this);

        // Register the item to a creative tab
        modEventBus.addListener(this::addCreative);

        // Register our mod's ModConfigSpec so that FML can create and load the config file for us
        modContainer.registerConfig(ModConfig.Type.COMMON, Config.SPEC);
    }

    private void commonSetup(FMLCommonSetupEvent event) {
        // Some common setup code
        LOGGER.info("HELLO FROM COMMON SETUP");

        // 装了 AE2 才注册终端定位器
        event.enqueueWork(com.dianzhong.lunyi.compat.ae2.Ae2Compat::registerLocators);
        event.enqueueWork(com.dianzhong.lunyi.compat.ae2.Ae2Compat::registerInfiniteStorageCell);

        if (Config.LOG_DIRT_BLOCK.getAsBoolean()) {
            LOGGER.info("DIRT BLOCK >> {}", BuiltInRegistries.BLOCK.getKey(Blocks.DIRT));
        }

        LOGGER.info("{}{}", Config.MAGIC_NUMBER_INTRODUCTION.get(), Config.MAGIC_NUMBER.getAsInt());

        Config.ITEM_STRINGS.get().forEach((item) -> LOGGER.info("ITEM >> {}", item));
    }

    private void addCreative(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.COMBAT) event.accept(ModItems.YAORI);
        if (event.getTabKey() == CreativeModeTabs.TOOLS_AND_UTILITIES) {
            event.accept(ModItems.MUCHU);
            event.accept(ModItems.GOLDEN_SCEPTER);
            event.accept(ModItems.MULTIBLOCK_BUILDER);
            event.accept(ModItems.PRISM_BUILDER);
            event.accept(ModItems.ARMILLARY_BUILDER);
        }
        // 刷怪蛋放进"刷怪蛋"页签
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(ModItems.WHEELCHAIR_SPAWN_EGG.get());
        }
        // 轮椅合成核心方块与作者玩偶
        if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
            event.accept(ModBlocks.WHEELCHAIR_CPU_ITEM.get());
            event.accept(ModBlocks.YHAA233_DOLL_ITEM.get());
            event.accept(ModBlocks.YHAA233_WHEELCHAIR_DOLL_ITEM.get());
        }
        if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) {
            ModBlocks.MACHINE_PARTS.forEach(part -> event.accept(part.get()));
        }
    }

    private void registerEntityAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.WHEELCHAIR.get(), WheelchairEntity.createAttributes().build());
    }

    // You can use SubscribeEvent and let the Event Bus discover methods to call
    @SubscribeEvent
    public void onServerStarting(ServerStartingEvent event) {
        // Do something when the server starts
        LOGGER.info("HELLO from server starting");
    }
}
