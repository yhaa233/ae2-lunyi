package com.dianzhong.lunyi.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Comparator;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import java.util.List;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.model.data.ModelData;
import org.joml.Matrix4f;

/** Cache section-local geometry so moving the projection only changes the draw transform. */
final class SpaceProjectionMesh implements AutoCloseable {
    private static final RenderType GHOST = RenderType.create("scepter_space_blocks",
            DefaultVertexFormat.BLOCK, VertexFormat.Mode.QUADS, 65536,
            RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.RENDERTYPE_CUTOUT_SHADER)
                    .setTextureState(RenderStateShard.BLOCK_SHEET_MIPPED)
                    .setLightmapState(RenderStateShard.LIGHTMAP)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .createCompositeState(false));

    private final SpacePreviewLevel view;
    private final Long2ObjectLinkedOpenHashMap<Section> sections = new Long2ObjectLinkedOpenHashMap<>();
    private final RandomSource random = RandomSource.create();
    private BlockPos lastOrigin;
    private long movedAt;

    SpaceProjectionMesh(SpacePreviewLevel view) {
        this.view = view;
        view.forEachSection(base -> sections.put(base.asLong(), new Section(base, view.cells(base))));
    }

    // Keep already uploaded buffers visible until their new neighbours have been meshed.
    void update(LongSet changed) {
        for (long key : changed) {
            var base = BlockPos.of(key);
            sections.computeIfAbsent(key, ignored -> new Section(base, view.cells(base)));
            for (int x = -16; x <= 16; x += 16) {
                for (int y = -16; y <= 16; y += 16) {
                    for (int z = -16; z <= 16; z += 16) {
                        var nearby = sections.get(BlockPos.offset(key, x, y, z));
                        if (nearby != null && nearby.built) nearby.dirty = true;
                    }
                }
            }
        }
    }

    private static final class Section {
        final BlockPos base;
        final List<BlockPos> animated = new ArrayList<>();
        VertexBuffer solid;
        VertexBuffer translucent;
        BlockPos tintOrigin;
        final SpacePreviewLevel.Cells cells;
        boolean built;
        boolean dirty;
        double distance;

        Section(BlockPos base, SpacePreviewLevel.Cells cells) {
            this.base = base;
            this.cells = cells;
        }

        void release() {
            if (solid != null) solid.close();
            if (translucent != null) translucent.close();
            animated.clear();
        }
    }

    void render(RenderLevelStageEvent event, BlockPos origin) {
        long now = Util.getMillis();
        if (!origin.equals(lastOrigin)) {
            lastOrigin = origin;
            movedAt = now;
        }
        List<Section> visible = new ArrayList<>();
        List<Section> missing = new ArrayList<>();
        List<Section> refresh = new ArrayList<>();
        var camera = event.getCamera().getPosition();
        for (Section section : sections.values()) {
            BlockPos pos = origin.offset(section.base);
            if (!event.getFrustum().isVisible(new AABB(pos).expandTowards(15, 15, 15).inflate(1))) continue;
            visible.add(section);
            if (!section.built) {
                section.distance = camera.distanceToSqr(pos.getX() + 8, pos.getY() + 8, pos.getZ() + 8);
                missing.add(section);
            } else if (section.dirty || (section.tintOrigin != null && !origin.equals(section.tintOrigin) && now - movedAt >= 150)) {
                refresh.add(section);
            }
        }
        if (!missing.isEmpty() || !refresh.isEmpty()) {
            missing.sort(Comparator.comparingDouble(section -> section.distance));
            // Build the nearest missing surfaces first. A tint refresh never starves new geometry.
            long deadline = System.nanoTime() + (missing.isEmpty() ? 2_000_000L : 5_000_000L);
            missing.addAll(refresh);
            ModelBlockRenderer.enableCaching();
            try {
                for (var section : missing) {
                    build(section, origin);
                    if (System.nanoTime() >= deadline) break;
                }
            } finally {
                ModelBlockRenderer.clearCache();
            }
        }

        var modelView = new Matrix4f(event.getModelViewMatrix()).mul(event.getPoseStack().last().pose());
        float[] previousColor = RenderSystem.getShaderColor().clone();
        GHOST.setupRenderState();
        try {
            RenderSystem.setShaderColor(1, 1, 1, 0.68f);
            var shader = RenderSystem.getShader();
            // Only the nearest solid surface should contribute to the final translucent colour.
            RenderSystem.colorMask(false, false, false, false);
            draw(visible, modelView, event.getProjectionMatrix(), shader, false);
            RenderSystem.colorMask(true, true, true, true);
            draw(visible, modelView, event.getProjectionMatrix(), shader, false);
            // Glass and liquids retain their own texture alpha, including values below the cutout threshold.
            RenderSystem.depthMask(false);
            draw(visible, modelView, event.getProjectionMatrix(),
                    GameRenderer.getRendertypeTranslucentMovingBlockShader(), true);
        } finally {
            RenderSystem.depthMask(true);
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.setShaderColor(previousColor[0], previousColor[1], previousColor[2], previousColor[3]);
            VertexBuffer.unbind();
            GHOST.clearRenderState();
        }
        if (visible.stream().anyMatch(section -> !section.animated.isEmpty())) {
            renderAnimated(visible, event.getPoseStack());
        }
    }

    private void renderAnimated(List<Section> visible, PoseStack poses) {
        var renderer = Minecraft.getInstance().getBlockRenderer();
        // Flush item render layers here, while the world camera transform is still active.
        try (var bytes = new ByteBufferBuilder(8192)) {
            var buffers = MultiBufferSource.immediate(bytes);
            for (var section : visible) {
                for (var pos : section.animated) {
                    poses.pushPose();
                    try {
                        poses.translate(pos.getX(), pos.getY(), pos.getZ());
                        renderer.renderSingleBlock(view.getBlockState(pos), poses, buffers,
                                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, null);
                    } finally {
                        poses.popPose();
                    }
                }
            }
            buffers.endBatch();
        }
    }

    private static void draw(List<Section> visible, Matrix4f modelView, Matrix4f projection,
                             ShaderInstance shader, boolean translucent) {
        for (var section : visible) {
            var buffer = translucent ? section.translucent : section.solid;
            if (buffer == null) continue;
            var base = section.base;
            var transform = new Matrix4f(modelView).translate(base.getX(), base.getY(), base.getZ());
            buffer.bind();
            buffer.drawWithShader(transform, projection, shader);
        }
    }

    private void build(Section section, BlockPos origin) {
        section.release();
        view.beginSection(origin);
        var renderer = Minecraft.getInstance().getBlockRenderer();
        var poses = new PoseStack();
        try (var solidBytes = new ByteBufferBuilder(65536); var translucentBytes = new ByteBufferBuilder(8192)) {
            var solid = new BufferBuilder(solidBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            var translucent = new BufferBuilder(translucentBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
            var cells = section.cells;
            var pos = new BlockPos.MutableBlockPos();
            for (int i = cells.occupied.nextSetBit(0); i >= 0; i = cells.occupied.nextSetBit(i + 1)) {
                pos.setWithOffset(section.base, i & 15, i >> 8, (i >> 4) & 15);
                var state = cells.states[i];
                var fluid = state.getFluidState();
                if (!fluid.isEmpty()) renderer.renderLiquid(pos, view, translucent, state, fluid);
                if (state.getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED) section.animated.add(pos.immutable());
                if (state.getRenderShape() != RenderShape.MODEL) continue;
                var model = renderer.getBlockModel(state);
                var data = model.getModelData(view, pos, state, ModelData.EMPTY);
                random.setSeed(state.getSeed(pos));
                for (var layer : model.getRenderTypes(state, random, data)) {
                    poses.pushPose();
                    poses.translate(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
                    var vertices = layer == RenderType.translucent() ? translucent : solid;
                    renderer.renderBatched(state, pos, view, poses, vertices, true, random, data, layer);
                    poses.popPose();
                }
            }
            section.solid = upload(solid);
            section.translucent = upload(translucent);
            section.tintOrigin = view.usedTint() ? origin : null;
            section.built = true;
            section.dirty = false;
        } finally {
            VertexBuffer.unbind();
        }
    }

    private static VertexBuffer upload(BufferBuilder vertices) {
        var mesh = vertices.build();
        if (mesh == null) return null;
        var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        buffer.bind();
        buffer.upload(mesh);
        return buffer;
    }

    @Override
    public void close() {
        sections.values().forEach(Section::release);
    }
}
