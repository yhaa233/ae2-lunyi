package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.compat.CreatIdCompat;
import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.throwables.MixinError;

public class Ae2LunyiMixinPlugin implements IMixinConfigPlugin {
    public static final String WCWT_MOD_ID = "wcwt";
    public static final String MIN_WCWT_VERSION_STRING = "1.3.8";
    public static final String WCWT_ROW_LAMBDA_DESC =
            "(ZLappeng/api/implementations/blockentities/PatternContainerGroup;Ljava/util/List;)V";

    private static final ArtifactVersion MIN_WCWT_VERSION = new DefaultArtifactVersion(MIN_WCWT_VERSION_STRING);
    private static final String WCWT_SEARCH_MIXIN = "com.dianzhong.lunyi.mixin.WcwtSearchMixin";
    private static final Set<String> WCWT_MIXINS = Set.of(
            WCWT_SEARCH_MIXIN,
            "com.dianzhong.lunyi.mixin.WcwtEntryAccess"
    );

    private String detectedWcwtVersion;

    @Override
    public void onLoad(String mixinPackage) {
        if (FMLLoader.getLoadingModList().getModFileById(CreatIdCompat.MOD_ID) != null) {
            return;
        }

        String message = CreatIdCompat.MISSING_MESSAGE;
        var logger = LoggerFactory.getLogger("ae2_lunyi");
        logger.error("Missing required mod creat_id: {}", message);
        if (FMLLoader.getDist().isClient()) {
            // 启动画面可能遮住原生弹窗，不能让主线程无限等待确认。
            Thread dialog = Thread.ofPlatform().daemon().name("AE2 Lunyi dependency error").start(() -> {
                try {
                    TinyFileDialogs.tinyfd_messageBox("AE2 轮椅", message, "ok", "error", true);
                } catch (RuntimeException | LinkageError e) {
                    logger.warn("Could not display the missing creat-id dialog", e);
                }
            });
            try {
                dialog.join(12_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        // MixinProcessor.selectConfigs 会捕获普通 Exception 并继续启动。
        throw new MixinError(message);
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.VariantCounterMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.NetworkCraftingSimulationStateMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.CraftAmountPlannerTakeoverMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.CraftConfirmLongAmountMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.CraftCpuStatusMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.ScepterGridNodeChannelMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.ScepterGridNodeStateBlockMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.ScepterGridNodeStatePartMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2") != null;
        }
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.Ae2tsExactCpuMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.Ae2tsTimePlanningMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.Ae2tsCpuStatusMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2ts") != null && mods.getModFileById("ae2") != null;
        }
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.Ae2ctPlanSummaryCompatMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2") != null && mods.getModFileById("ae2ct") != null;
        }
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.Ae2ltBigConfirmCompatMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2") != null && mods.getModFileById("ae2lt") != null;
        }
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.CraftAmountLongScreenMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2") != null && mods.getModFileById("ae2lt") == null;
        }
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.EaepNetworkItemCacheMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.EaepCraftableKeyResolverMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null
                    && mods.getModFileById("ae2") != null
                    && mods.getModFileById("extendedae_plus") != null;
        }
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.GalaxyBigAmountScreenMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2") != null;
        }
        if (!WCWT_MIXINS.contains(mixinClassName)) {
            return true;
        }
        String version = detectWcwtVersion();
        if (version == null) {
            return false;
        }
        detectedWcwtVersion = version;
        validateWcwtVersion(version);
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (!WCWT_SEARCH_MIXIN.equals(mixinClassName)) {
            return;
        }
        boolean hasRowLambda = targetClass.methods.stream().anyMatch(m -> WCWT_ROW_LAMBDA_DESC.equals(m.desc));
        if (!hasRowLambda) {
            String ver = detectedWcwtVersion != null ? detectedWcwtVersion : "unknown";
            throw new IllegalStateException(
                    "WcwtSearchMixin 无法适配当前 wcwt 版本 (" + ver
                            + ")：未找到 wcwt 1.3.8+ 的 rebuildPatternManagementRows 行构建方法签名 "
                            + WCWT_ROW_LAMBDA_DESC
                            + "。如当前 wcwt 版本低于 1.3.8，请升级至 1.3.8 及以上版本。"
            );
        }
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    public static boolean isWcwtVersionSupported(String version) {
        if (version == null || version.isBlank()) {
            return false;
        }
        return new DefaultArtifactVersion(version.trim()).compareTo(MIN_WCWT_VERSION) >= 0;
    }

    public static void validateWcwtVersion(String version) {
        if (!isWcwtVersionSupported(version)) {
            throw new IllegalStateException(
                    "WcwtSearchMixin 不支持当前 wcwt 版本 (" + version
                            + ")：当前版本低于 1.3.8，ae2_lunyi 仅适配 wcwt 1.3.8 及以上版本，请升级 wcwt 至 1.3.8 或更高版本。"
            );
        }
    }

    private static String detectWcwtVersion() {
        LoadingModList loadingModList = FMLLoader.getLoadingModList();
        if (loadingModList == null) {
            return null;
        }
        ModFileInfo modFile = loadingModList.getModFileById(WCWT_MOD_ID);
        if (modFile == null) {
            return null;
        }
        return modFile.getMods().stream()
                .filter(info -> WCWT_MOD_ID.equals(info.getModId()))
                .map(info -> info.getVersion().toString())
                .findFirst()
                .orElseGet(modFile::versionString);
    }
}
