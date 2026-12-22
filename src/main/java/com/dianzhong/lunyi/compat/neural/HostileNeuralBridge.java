package com.dianzhong.lunyi.compat.neural;

import com.dianzhong.lunyi.ae2lunyi;
import com.dianzhong.lunyi.block.AstralNeuralData;
import com.dianzhong.lunyi.block.AstralSeedVaultData;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * 敌对神经网络（Hostile Neural Networks）无编译依赖反射桥。
 * <p>
 * 仅在安装 {@code hostilenetworks} 时激活：
 * <ul>
 *   <li>识别所有已绑定目标的 {@code hostilenetworks:data_model}（含故障等级，自动拒绝空白模型框架）；</li>
 *   <li>读取 DataModel 的 {@code fabDrops()}、{@code getPredictionDrop()}、{@code baseDrop()} 及动态等级/准确率；</li>
 *   <li>按当前模型准确率滚动计算产出，每周期自动为未达最高等级（自我意识）的模型 +1 数据；</li>
 *   <li>取出/拆除时按升级后的实际数据重建数据模型物品栈，保留全部训练进度。</li>
 * </ul>
 */
public final class HostileNeuralBridge {
    public static final String MOD_ID = "hostilenetworks";
    public static final String DATA_MODEL_ITEM_ID = "hostilenetworks:data_model";

    public record ParsedModel(
            String modelId,
            String displayName,
            int data
    ) {}

    public record ModelStatus(
            String tierName,
            int tierColor,
            int nextTierData,
            int maxTierData,
            boolean isMaxTier,
            boolean canSim,
            float accuracy
    ) {
        public static final ModelStatus UNKNOWN = new ModelStatus("", 0xFFAAAAAA, 0, 0, false, false, 0.0f);
    }

    public record ProducedItem(ItemStack stack, long amount) {}

    public record CycleResult(List<ProducedItem> outputs, boolean upgraded, boolean tierChanged) {
        public static final CycleResult EMPTY = new CycleResult(List.of(), false, false);
    }

    private static boolean checked;
    private static boolean hnnLoaded;
    private static boolean reflectionReady;

    private static Class<?> dataModelItemClass;
    private static Method getStoredModelMethod;
    private static Method setStoredModelHolderMethod;
    private static Method getDataMethod;
    private static Method setDataMethod;

    private static Method holderIsBoundMethod;
    private static Method holderGetMethod;
    private static Method holderGetIdMethod;

    private static Object dataModelRegistryInstance;
    private static Method registryGetValueMethod;
    private static Method registryHolderMethod;

    private static Method modelBaseDropMethod;
    private static Method modelPredictionDropMethod;
    private static Method modelFabDropsMethod;
    private static Method modelRequiredDataMethod;

    private static Method tierGetMaxMethod;
    private static Method tierGetByDataMethod;
    private static Method tierNextMethod;

    private static Method tierComponentMethod;
    private static Method tierIsMaxMethod;
    private static Method tierAccuracyMethod;
    private static Method tierCanSimMethod;
    private static Method tierColorValueMethod;

    private static Field continuousAccuracyField;

    private HostileNeuralBridge() {}

    public static boolean isLoaded() {
        init();
        return hnnLoaded;
    }

    private static void init() {
        if (checked) {
            return;
        }
        checked = true;
        hnnLoaded = ModList.get() != null && ModList.get().isLoaded(MOD_ID);
        if (!hnnLoaded) {
            return;
        }
        try {
            dataModelItemClass = Class.forName("dev.shadowsoffire.hostilenetworks.item.DataModelItem");
            Class<?> holderClass = Class.forName("dev.shadowsoffire.placebo.reload.DynamicHolder");
            Class<?> dataModelClass = Class.forName("dev.shadowsoffire.hostilenetworks.data.DataModel");
            Class<?> dataModelRegistryClass = Class.forName("dev.shadowsoffire.hostilenetworks.data.DataModelRegistry");
            Class<?> modelTierClass = Class.forName("dev.shadowsoffire.hostilenetworks.data.ModelTier");
            Class<?> modelTierRegistryClass = Class.forName("dev.shadowsoffire.hostilenetworks.data.ModelTierRegistry");

            getStoredModelMethod = dataModelItemClass.getMethod("getStoredModel", ItemStack.class);
            setStoredModelHolderMethod = dataModelItemClass.getMethod("setStoredModel", ItemStack.class, holderClass);
            getDataMethod = dataModelItemClass.getMethod("getData", ItemStack.class);
            setDataMethod = dataModelItemClass.getMethod("setData", ItemStack.class, int.class);

            holderIsBoundMethod = holderClass.getMethod("isBound");
            holderGetMethod = holderClass.getMethod("get");
            holderGetIdMethod = holderClass.getMethod("getId");

            Field instField = dataModelRegistryClass.getField("INSTANCE");
            dataModelRegistryInstance = instField.get(null);
            registryGetValueMethod = dataModelRegistryClass.getMethod("getValue", ResourceLocation.class);
            registryHolderMethod = dataModelRegistryClass.getMethod("holder", ResourceLocation.class);

            modelBaseDropMethod = dataModelClass.getMethod("baseDrop");
            modelPredictionDropMethod = dataModelClass.getMethod("getPredictionDrop");
            modelFabDropsMethod = dataModelClass.getMethod("fabDrops");
            modelRequiredDataMethod = dataModelClass.getMethod("getRequiredData", modelTierClass);

            tierGetMaxMethod = modelTierRegistryClass.getMethod("getMaxTier");
            tierGetByDataMethod = modelTierRegistryClass.getMethod("getByData", dataModelClass, int.class);
            tierNextMethod = modelTierRegistryClass.getMethod("next", modelTierClass);

            tierComponentMethod = modelTierClass.getMethod("getComponent");
            tierIsMaxMethod = modelTierClass.getMethod("isMax");
            tierAccuracyMethod = modelTierClass.getMethod("accuracy");
            tierCanSimMethod = modelTierClass.getMethod("canSim");
            tierColorValueMethod = modelTierClass.getMethod("colorValue");

            try {
                Class<?> cfgClass = Class.forName("dev.shadowsoffire.hostilenetworks.HostileConfig");
                continuousAccuracyField = cfgClass.getField("continuousAccuracy");
            } catch (Throwable ignored) {
                continuousAccuracyField = null;
            }
            reflectionReady = true;
        } catch (Throwable t) {
            reflectionReady = false;
            ae2lunyi.LOGGER.warn("HostileNeuralNetworks bridge reflection init failed", t);
        }
    }

    /** 判断某档模拟研究材料物品是否在当前注册表中存在。 */
    public static boolean isResearchTierPresent(int tier) {
        String id = AstralNeuralData.researchItemId(tier);
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl != null && BuiltInRegistries.ITEM.containsKey(rl) && BuiltInRegistries.ITEM.get(rl) != Items.AIR;
    }

    /** 判断物品是否为已绑定生物/方块的敌对神经网络数据模型（接受含故障在内的所有等级）。 */
    public static boolean isAcceptableModel(ItemStack stack) {
        return parseModel(stack) != null;
    }

    /** 解析数据模型，提取模型 ID、显示名与当前数据值；无效或空白模型返回 {@code null}。 */
    @Nullable
    public static ParsedModel parseModel(ItemStack stack) {
        init();
        if (!hnnLoaded || !reflectionReady || stack == null || stack.isEmpty()) {
            return null;
        }
        if (!dataModelItemClass.isInstance(stack.getItem())) {
            return null;
        }
        try {
            Object holder = getStoredModelMethod.invoke(null, stack);
            if (holder == null || !Boolean.TRUE.equals(holderIsBoundMethod.invoke(holder))) {
                return null;
            }
            Object idObj = holderGetIdMethod.invoke(holder);
            if (!(idObj instanceof ResourceLocation rl)) {
                return null;
            }
            Object rawData = getDataMethod.invoke(null, stack);
            int data = rawData instanceof Integer n ? Math.max(0, n) : 0;
            String displayName = stack.getHoverName().getString();
            return new ParsedModel(rl.toString(), displayName, data);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to parse HostileNeuralNetworks data model {}", stack, t);
            return null;
        }
    }

    /** 根据模型 ID 与当前数据值构造对应数据模型物品栈（用于图标渲染、取出与拆除返还）。 */
    public static ItemStack createModelStack(String modelId, int data) {
        init();
        ResourceLocation itemRl = ResourceLocation.tryParse(DATA_MODEL_ITEM_ID);
        if (itemRl == null || !BuiltInRegistries.ITEM.containsKey(itemRl)) {
            return ItemStack.EMPTY;
        }
        Item item = BuiltInRegistries.ITEM.get(itemRl);
        if (item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = new ItemStack(item, 1);
        if (!hnnLoaded || !reflectionReady || modelId == null || modelId.isEmpty()) {
            return stack;
        }
        try {
            ResourceLocation modelRl = ResourceLocation.tryParse(modelId);
            if (modelRl != null) {
                Object holder = registryHolderMethod.invoke(dataModelRegistryInstance, modelRl);
                if (holder != null) {
                    setStoredModelHolderMethod.invoke(null, stack, holder);
                }
            }
            setDataMethod.invoke(null, stack, Math.max(0, data));
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to create HostileNeuralNetworks data model stack for {}", modelId, t);
        }
        return stack;
    }

    /** 查询指定模型与数据值对应的等级名称、颜色、下一档所需数据及准确率。 */
    public static ModelStatus describeModelStatus(String modelId, int data) {
        init();
        Object model = lookupModel(modelId);
        if (model == null) {
            return ModelStatus.UNKNOWN;
        }
        try {
            int safeData = Math.max(0, data);
            Object tier = tierGetByDataMethod.invoke(null, model, safeData);
            Object maxTier = tierGetMaxMethod.invoke(null);
            if (tier == null || maxTier == null) {
                return ModelStatus.UNKNOWN;
            }
            Object nextTier = tierNextMethod.invoke(null, tier);
            boolean isMax = Boolean.TRUE.equals(tierIsMaxMethod.invoke(tier));
            boolean canSim = Boolean.TRUE.equals(tierCanSimMethod.invoke(tier));
            int color = tierColorValueMethod.invoke(tier) instanceof Integer c ? (0xFF000000 | (c & 0xFFFFFF)) : 0xFFAAAAAA;
            String tierName = tierComponentMethod.invoke(tier) instanceof Component comp ? comp.getString() : "";
            int maxData = invokeRequiredData(model, maxTier);
            int nextData = isMax ? maxData : invokeRequiredData(model, nextTier);
            float acc = canSim ? computeAccuracy(model, tier, safeData) : 0.0f;
            return new ModelStatus(tierName, color, nextData, maxData, isMax, canSim, acc);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to describe HNN model status for {}", modelId, t);
            return ModelStatus.UNKNOWN;
        }
    }

    /** 生成界面展示用的产物摘要（战利品列表；开启预测开关时附带预测产物）。 */
    @SuppressWarnings("unchecked")
    public static String formatOutputSummary(String modelId, boolean outputPrediction) {
        init();
        Object model = lookupModel(modelId);
        if (model == null) {
            return "";
        }
        try {
            List<String> parts = new ArrayList<>();
            Object rawDrops = modelFabDropsMethod.invoke(model);
            if (rawDrops instanceof List<?> drops) {
                for (Object obj : drops) {
                    if (obj instanceof ItemStack st && !st.isEmpty()) {
                        String name = st.getHoverName().getString();
                        parts.add(st.getCount() > 1 ? name + "×" + st.getCount() : name);
                    }
                }
            }
            if (outputPrediction) {
                if (modelPredictionDropMethod.invoke(model) instanceof ItemStack pred && !pred.isEmpty()) {
                    parts.add(pred.getHoverName().getString());
                }
                if (modelBaseDropMethod.invoke(model) instanceof ItemStack base && !base.isEmpty()) {
                    parts.add(base.getHoverName().getString());
                }
            }
            return String.join(", ", parts);
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 对一组同种数据模型执行一次模拟周期：
     * <ul>
     *   <li>故障等级（{@code !canSim}）产出为 0，仅每周期自动 +1 数据直至升级到基础及以上；</li>
     *   <li>基础及以上按模型当前准确率计算产出次数（自我意识为 100% 稳定产出），同时未满级模型每周期 +1 数据；</li>
     *   <li>战利品制造器中的全部掉落物同时产出；开启独立预测开关时，同时额外产出生物预测产物与通用维度预测产物。</li>
     * </ul>
     */
    @SuppressWarnings("unchecked")
    public static CycleResult simulateAndUpgradeCycle(AstralNeuralData.ModelEntry entry,
                                                      long yieldMult, RandomSource random) {
        init();
        if (entry == null || entry.dataValues.isEmpty() || yieldMult <= 0L) {
            return CycleResult.EMPTY;
        }
        Object model = lookupModel(entry.modelId);
        if (model == null) {
            return CycleResult.EMPTY;
        }
        try {
            Object maxTier = tierGetMaxMethod.invoke(null);
            int maxData = maxTier != null ? invokeRequiredData(model, maxTier) : 0;

            long totalHits = 0L;
            long activeModels = 0L;
            boolean upgraded = false;
            boolean tierChanged = false;

            for (int i = 0; i < entry.dataValues.size(); i++) {
                int data = Math.max(0, entry.dataValues.get(i));
                Object tier = tierGetByDataMethod.invoke(null, model, data);
                if (tier != null && Boolean.TRUE.equals(tierCanSimMethod.invoke(tier))) {
                    activeModels++;
                    float acc = computeAccuracy(model, tier, data);
                    totalHits += rollAccuracy(acc, random);
                }
                if (data < maxData) {
                    int nextData = data + 1;
                    entry.dataValues.set(i, nextData);
                    upgraded = true;
                    Object afterTier = tierGetByDataMethod.invoke(null, model, nextData);
                    if (tier != afterTier && (tier == null || !tier.equals(afterTier))) {
                        tierChanged = true;
                    }
                }
            }
            if (upgraded) {
                entry.sortDescending();
            }

            List<ProducedItem> outputs = new ArrayList<>();
            if (totalHits > 0L) {
                Object rawDrops = modelFabDropsMethod.invoke(model);
                if (rawDrops instanceof List<?> drops) {
                    for (Object obj : drops) {
                        if (obj instanceof ItemStack drop && !drop.isEmpty()) {
                            long baseCount = Math.max(1L, drop.getCount());
                            long amount = AstralSeedVaultData.saturatingMul(
                                    AstralSeedVaultData.saturatingMul(baseCount, totalHits), yieldMult);
                            if (amount > 0L) {
                                outputs.add(new ProducedItem(drop.copyWithCount(1), amount));
                            }
                        }
                    }
                }
                if (entry.outputPrediction) {
                    Object rawPred = modelPredictionDropMethod.invoke(model);
                    if (rawPred instanceof ItemStack pred && !pred.isEmpty()) {
                        long predAmount = AstralSeedVaultData.saturatingMul(
                                AstralSeedVaultData.saturatingMul(Math.max(1L, pred.getCount()), totalHits), yieldMult);
                        if (predAmount > 0L) {
                            outputs.add(new ProducedItem(pred.copyWithCount(1), predAmount));
                        }
                    }
                }
            }
            if (entry.outputPrediction && activeModels > 0L) {
                Object rawBase = modelBaseDropMethod.invoke(model);
                if (rawBase instanceof ItemStack base && !base.isEmpty()) {
                    long baseAmount = AstralSeedVaultData.saturatingMul(
                            AstralSeedVaultData.saturatingMul(Math.max(1L, base.getCount()), activeModels), yieldMult);
                    if (baseAmount > 0L) {
                        outputs.add(new ProducedItem(base.copyWithCount(1), baseAmount));
                    }
                }
            }
            return new CycleResult(outputs, upgraded, tierChanged);
        } catch (Throwable t) {
            ae2lunyi.LOGGER.debug("Failed to simulate HNN model {}", entry.modelId, t);
            return CycleResult.EMPTY;
        }
    }

    /** 按 HNN 原版 {@code DataModelInstance.rollPredictions} 规则由准确率滚动产出次数。 */
    public static int rollAccuracy(float accuracy, @Nullable RandomSource random) {
        if (accuracy <= 0.0f) {
            return 0;
        }
        int guaranteed = (int) accuracy;
        float frac = accuracy - guaranteed;
        if (frac > 0.0f && random != null && random.nextFloat() < frac) {
            guaranteed++;
        }
        return guaranteed;
    }

    @Nullable
    private static Object lookupModel(String modelId) {
        if (!hnnLoaded || !reflectionReady || modelId == null || modelId.isEmpty() || dataModelRegistryInstance == null) {
            return null;
        }
        ResourceLocation rl = ResourceLocation.tryParse(modelId);
        if (rl == null) {
            return null;
        }
        try {
            return registryGetValueMethod.invoke(dataModelRegistryInstance, rl);
        } catch (Throwable t) {
            return null;
        }
    }

    private static float computeAccuracy(Object model, Object tier, int data) throws Throwable {
        float baseAcc = tierAccuracyMethod.invoke(tier) instanceof Float f ? f : 0.0f;
        boolean continuous = true;
        if (continuousAccuracyField != null) {
            try {
                continuous = continuousAccuracyField.getBoolean(null);
            } catch (Throwable ignored) {
                continuous = true;
            }
        }
        if (!continuous || Boolean.TRUE.equals(tierIsMaxMethod.invoke(tier))) {
            return baseAcc;
        }
        Object nextTier = tierNextMethod.invoke(null, tier);
        if (nextTier == null) {
            return baseAcc;
        }
        int tierData = invokeRequiredData(model, tier);
        int nextTierData = invokeRequiredData(model, nextTier);
        int span = nextTierData - tierData;
        if (span <= 0) {
            return baseAcc;
        }
        float nextAcc = tierAccuracyMethod.invoke(nextTier) instanceof Float f ? f : baseAcc;
        int progress = Math.max(0, Math.min(span, data - tierData));
        return baseAcc + (nextAcc - baseAcc) * (progress / (float) span);
    }

    private static int invokeRequiredData(Object model, Object tier) throws Throwable {
        if (tier == null) {
            return 0;
        }
        Object raw = modelRequiredDataMethod.invoke(model, tier);
        return raw instanceof Integer n ? Math.max(0, n) : 0;
    }
}
