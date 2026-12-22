package com.dianzhong.lunyi.mixin;

import java.util.List;
import java.util.Set;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.fml.loading.moddiscovery.ModFileInfo;
import org.apache.maven.artifact.versioning.ArtifactVersion;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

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
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.VariantCounterMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.NetworkCraftingSimulationStateMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.CraftConfirmLongAmountMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.CraftCpuStatusMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.ScepterGridNodeChannelMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.ScepterGridNodeStateBlockMixin")
                || mixinClassName.equals("com.dianzhong.lunyi.mixin.ScepterGridNodeStatePartMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2") != null;
        }
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.Ae2tsExactCpuMixin")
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
        if (mixinClassName.equals("com.dianzhong.lunyi.mixin.GalaxyBigAmountScreenMixin")) {
            LoadingModList mods = FMLLoader.getLoadingModList();
            return mods != null && mods.getModFileById("ae2") != null && mods.getModFileById("ae2_gvt") == null;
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
