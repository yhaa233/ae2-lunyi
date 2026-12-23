package com.dianzhong.lunyi.compat.ae2;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.inventories.InternalInventory;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.stacks.GenericStack;
import appeng.helpers.patternprovider.PatternContainer;
import com.dianzhong.lunyi.block.AstralProjectorBlock;
import com.dianzhong.lunyi.block.HolographicCoreBlock;
import com.dianzhong.lunyi.compat.ae2.planner.RecipeValidator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

/**
 * 一键迁移 AE2 网络中所有样板到星渊仪样板仓。
 * <p>
 * 迁移前先对每张样板进行解码、{@link RecipeValidator} 校验与去重指纹比对：
 * 只有校验通过且星渊仪内尚未收录的样板才会被拉取，不通过或重复的样板保留在原容器中不动。
 */
final class AstralPatternMigrator {
    private AstralPatternMigrator() {}

    static Ae2Compat.MigrationResult migrate(Level level, HolographicCoreBlock.Core core,
                                             AstralProjectorBlock.Projector projector) {
        if (level == null || level.isClientSide() || !core.isIntegrated()) {
            return new Ae2Compat.MigrationResult(false, 0, 0, 0, 0);
        }
        if (!(core.aeNodeBridge() instanceof HolographicCoreAeNode aeNode)) {
            return new Ae2Compat.MigrationResult(false, 0, 0, 0, 0);
        }
        IGridNode selfNode = aeNode.getActionableNode();
        IGrid grid = selfNode == null ? null : selfNode.getGrid();
        if (grid == null || !HolographicCoreAeNode.hasExternalNetwork(grid)) {
            return new Ae2Compat.MigrationResult(false, 0, 0, 0, 0);
        }

        List<ItemStack> dest = projector.getPatterns();
        Set<String> existingSignatures = new HashSet<>();
        for (ItemStack existing : dest) {
            if (existing.isEmpty()) {
                continue;
            }
            IPatternDetails decoded = PatternDetailsHelper.decodePattern(existing, level);
            if (decoded != null) {
                existingSignatures.add(signatureOf(decoded));
            }
        }

        int scannedContainers = 0;
        int migrated = 0;
        int skippedDuplicate = 0;
        int skippedInvalid = 0;
        Set<InternalInventory> visitedInventories = new HashSet<>();

        for (IGridNode node : grid.getNodes()) {
            Object owner = node.getOwner();
            if (!(owner instanceof PatternContainer container)) {
                continue;
            }
            if (owner instanceof AstralPatternContainer astral && astral.isSameProjector(projector)) {
                continue;
            }
            InternalInventory inv = container.getTerminalPatternInventory();
            if (inv == null || inv.size() <= 0 || !visitedInventories.add(inv)) {
                continue;
            }
            scannedContainers++;
            for (int slot = 0; slot < inv.size(); slot++) {
                ItemStack stack = inv.getStackInSlot(slot);
                if (stack.isEmpty() || !PatternDetailsHelper.isEncodedPattern(stack)) {
                    continue;
                }
                IPatternDetails details = PatternDetailsHelper.decodePattern(stack, level);
                if (details == null || RecipeValidator.check(level, details) != RecipeValidator.Check.OK) {
                    skippedInvalid++;
                    continue;
                }
                String sig = signatureOf(details);
                if (existingSignatures.contains(sig)) {
                    skippedDuplicate++;
                    continue;
                }
                ItemStack extracted = inv.extractItem(slot, stack.getCount(), false);
                if (extracted.isEmpty()) {
                    continue;
                }
                dest.add(extracted.copyWithCount(1));
                existingSignatures.add(sig);
                migrated++;
            }
        }

        if (migrated > 0) {
            projector.patternsChanged();
        }
        return new Ae2Compat.MigrationResult(true, migrated, skippedDuplicate, skippedInvalid, scannedContainers);
    }

    /** 校验一张样板是否允许进入星渊仪样板仓，并返回其去重指纹；不合格返回 null。 */
    @Nullable
    static String validateAndFingerprint(Level level, ItemStack stack) {
        if (level == null || stack.isEmpty() || !PatternDetailsHelper.isEncodedPattern(stack)) {
            return null;
        }
        IPatternDetails details = PatternDetailsHelper.decodePattern(stack, level);
        if (details == null || RecipeValidator.check(level, details) != RecipeValidator.Check.OK) {
            return null;
        }
        return signatureOf(details);
    }

    /** 构造样板的规范化去重指纹（按输入输出键与数量排序，不受槽位顺序影响）。 */
    static String signatureOf(IPatternDetails details) {
        List<String> inParts = new ArrayList<>();
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0) {
                continue;
            }
            StringBuilder opt = new StringBuilder();
            for (int i = 0; i < possible.length; i++) {
                if (i > 0) {
                    opt.append('|');
                }
                opt.append(possible[i].what().getType().getId())
                        .append('/')
                        .append(AeKeyComponentIdentity.reserveKey(possible[i].what()))
                        .append('*')
                        .append(possible[i].amount() * input.getMultiplier());
            }
            inParts.add(opt.toString());
        }
        inParts.sort(Comparator.naturalOrder());

        List<String> outParts = new ArrayList<>();
        for (GenericStack out : details.getOutputs()) {
            outParts.add(out.what().getType().getId() + "/" + AeKeyComponentIdentity.reserveKey(out.what()) + "*" + out.amount());
        }
        outParts.sort(Comparator.naturalOrder());
        return String.join("+", inParts) + "=>" + String.join("+", outParts);
    }

    /** 构造样板的可搜索文本（产物名 + 产物 ID + 材料名 + 材料 ID），供样板仓搜索栏使用。 */
    static String searchableText(Level level, ItemStack stack) {
        String base = stack.getHoverName().getString();
        if (level == null || stack.isEmpty()) {
            return base.toLowerCase(java.util.Locale.ROOT);
        }
        IPatternDetails details = PatternDetailsHelper.decodePattern(stack, level);
        if (details == null) {
            return base.toLowerCase(java.util.Locale.ROOT);
        }
        StringBuilder outputs = new StringBuilder(base);
        for (GenericStack out : details.getOutputs()) {
            outputs.append('\n').append(out.what().getDisplayName().getString());
        }
        return PatternSearchText.withMaterials(outputs.toString(), details);
    }
}
