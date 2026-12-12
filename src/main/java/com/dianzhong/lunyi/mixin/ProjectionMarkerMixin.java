package com.dianzhong.lunyi.mixin;

import com.dianzhong.lunyi.network.StructurePreviewWorld;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TemplateStructurePiece;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(TemplateStructurePiece.class)
abstract class ProjectionMarkerMixin {
    @WrapOperation(method = "postProcess", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/structure/TemplateStructurePiece;handleDataMarker(Ljava/lang/String;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/ServerLevelAccessor;Lnet/minecraft/util/RandomSource;Lnet/minecraft/world/level/levelgen/structure/BoundingBox;)V"))
    private void ae2lunyi$processMarker(TemplateStructurePiece piece, String name, BlockPos pos,
                                       ServerLevelAccessor level, RandomSource random, BoundingBox box,
                                       Operation<Void> original) {
        try {
            original.call(piece, name, pos, level, random, box);
        } catch (StructurePreviewWorld.NeedsServerLevel deferred) {
            // Retry just this marker at the rotated destination. Continue processing the rest of the template.
            StructurePreviewWorld.deferMarker(level, pos, (target, server, rng, bounds) ->
                    original.call(piece, name, target, server, rng, bounds));
        }
    }
}
