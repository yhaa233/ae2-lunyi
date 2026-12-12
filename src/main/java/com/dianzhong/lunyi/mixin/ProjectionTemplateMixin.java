package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.network.StructurePreviewWorld;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Defer template entities until placement. The preview world cannot expose a writable ServerLevel. */
@Mixin(StructureTemplate.class)
abstract class ProjectionTemplateMixin {
    @Shadow @Final private List<StructureTemplate.StructureEntityInfo> entityInfoList;

    @WrapOperation(method = "placeInWorld", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;processBlockInfos(Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructurePlaceSettings;Ljava/util/List;Lnet/minecraft/world/level/levelgen/structure/templatesystem/StructureTemplate;)Ljava/util/List;"))
    private List<StructureTemplate.StructureBlockInfo> ae2lunyi$processChunk(ServerLevelAccessor level, BlockPos offset,
            BlockPos pivot, StructurePlaceSettings settings, List<StructureTemplate.StructureBlockInfo> blocks,
            StructureTemplate template, Operation<List<StructureTemplate.StructureBlockInfo>> original) {
        var subset = StructurePreviewWorld.chunkBlocks(level, offset, settings, blocks);
        return original.call(level, offset, pivot, settings, subset, template);
    }

    @Inject(method = "addEntitiesToWorld", at = @At("HEAD"), cancellable = true)
    private void ae2lunyi$captureEntities(ServerLevelAccessor level, BlockPos offset,
                                         StructurePlaceSettings settings, CallbackInfo ci) {
        if (StructurePreviewWorld.captureEntities(level, (StructureTemplate) (Object) this,
                offset, settings, entityInfoList)) ci.cancel();
    }
}
