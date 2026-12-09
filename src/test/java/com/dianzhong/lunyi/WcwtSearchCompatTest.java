package com.dianzhong.lunyi;

import static org.junit.jupiter.api.Assertions.*;

import com.dianzhong.lunyi.mixin.Ae2LunyiMixinPlugin;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.injection.selectors.MatchResult;
import org.spongepowered.asm.mixin.injection.struct.MemberInfo;

class WcwtSearchCompatTest {
    private static final String OWNER = "com/lhy/wcwt/client/WirelessComprehensiveWorkTerminalScreen";
    private static final String LEGACY_LAMBDA_DESC =
            "(Lappeng/api/implementations/blockentities/PatternContainerGroup;Ljava/util/List;)V";

    @Test
    void acceptsWcwt138AndAbove() {
        for (String version : List.of("1.3.8", "1.3.9", "1.3.12", "1.3.20", "1.4.0", "2.0.0", "3.8")) {
            assertTrue(Ae2LunyiMixinPlugin.isWcwtVersionSupported(version), version);
            assertDoesNotThrow(() -> Ae2LunyiMixinPlugin.validateWcwtVersion(version), version);
        }
    }

    @Test
    void rejectsWcwtBelow138WithClearMessage() {
        for (String version : List.of("1.3.2-hotfix", "1.3.7", "1.3.0", "1.2.9", "1.3.8-beta.1")) {
            assertFalse(Ae2LunyiMixinPlugin.isWcwtVersionSupported(version), version);
            IllegalStateException ex = assertThrows(
                    IllegalStateException.class,
                    () -> Ae2LunyiMixinPlugin.validateWcwtVersion(version),
                    version
            );
            assertTrue(ex.getMessage().contains(version), ex.getMessage());
            assertTrue(ex.getMessage().contains("1.3.8"), ex.getMessage());
        }
    }

    @Test
    void descriptorSelectorMatchesAll138PlusRowLambdasAndRejects132() {
        MemberInfo selector = MemberInfo.parse(Ae2LunyiMixinPlugin.WCWT_ROW_LAMBDA_DESC, null);
        assertDoesNotThrow(selector::validate);
        assertNull(selector.getName());
        assertEquals(Ae2LunyiMixinPlugin.WCWT_ROW_LAMBDA_DESC, selector.getDesc());

        assertEquals(MatchResult.EXACT_MATCH,
                selector.matches(OWNER, "lambda$rebuildPatternManagementRows$50", Ae2LunyiMixinPlugin.WCWT_ROW_LAMBDA_DESC));
        assertEquals(MatchResult.EXACT_MATCH,
                selector.matches(OWNER, "lambda$rebuildPatternManagementRows$62", Ae2LunyiMixinPlugin.WCWT_ROW_LAMBDA_DESC));
        assertEquals(MatchResult.EXACT_MATCH,
                selector.matches(OWNER, "lambda$rebuildPatternManagementRows$63", Ae2LunyiMixinPlugin.WCWT_ROW_LAMBDA_DESC));
        assertEquals(MatchResult.EXACT_MATCH,
                selector.matches(OWNER, "lambda$rebuildPatternManagementRows$99", Ae2LunyiMixinPlugin.WCWT_ROW_LAMBDA_DESC));

        assertEquals(MatchResult.NONE,
                selector.matches(OWNER, "lambda$rebuildPatternManagementRows$47", LEGACY_LAMBDA_DESC));
        assertEquals(MatchResult.NONE,
                selector.matches(OWNER, "rebuildPatternManagementRows", "()V"));
    }

    @Test
    void preApplyGuardRejectsLegacyClassWithout138RowLambda() {
        Ae2LunyiMixinPlugin plugin = new Ae2LunyiMixinPlugin();

        ClassNode v138 = new ClassNode();
        v138.methods.add(new MethodNode(
                Opcodes.ACC_PRIVATE, "lambda$rebuildPatternManagementRows$50",
                Ae2LunyiMixinPlugin.WCWT_ROW_LAMBDA_DESC, null, null));
        assertDoesNotThrow(() -> plugin.preApply(
                "com.lhy.wcwt.client.WirelessComprehensiveWorkTerminalScreen",
                v138,
                "com.dianzhong.lunyi.mixin.WcwtSearchMixin",
                null));

        ClassNode v132 = new ClassNode();
        v132.methods.add(new MethodNode(
                Opcodes.ACC_PRIVATE, "lambda$rebuildPatternManagementRows$47",
                LEGACY_LAMBDA_DESC, null, null));
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> plugin.preApply(
                "com.lhy.wcwt.client.WirelessComprehensiveWorkTerminalScreen",
                v132,
                "com.dianzhong.lunyi.mixin.WcwtSearchMixin",
                null));
        assertTrue(ex.getMessage().contains("1.3.8"), ex.getMessage());
    }
}
