package com.benbenlaw.appliedsticks.event;

import appeng.api.ids.AEComponents;
import com.benbenlaw.appliedsticks.AppliedSticks;
import com.benbenlaw.appliedsticks.client.ClientStickJobHandler;
import com.mojang.blaze3d.vertex.PoseStack;
import mrbysco.constructionstick.basics.StickUtil;
import mrbysco.constructionstick.client.KeybindHandler;
import mrbysco.constructionstick.items.stick.ItemStick;
import mrbysco.constructionstick.stick.StickJob;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.CustomBlockOutlineRenderer;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

import java.util.List;
import java.util.Set;

@EventBusSubscriber(modid = AppliedSticks.MOD_ID, value = Dist.CLIENT)
class ClientEvents {

    @SubscribeEvent
    public static void tooltipEvent(ItemTooltipEvent event) {
        ItemStack stack = event.getItemStack();
        List<Component> lines = event.getToolTip();

        if (!Minecraft.getInstance().hasShiftDown()) return;

        int upgradesIndex = lines.size();
        for (int i = 0; i < lines.size(); i++) {
            String text = lines.get(i).getString().toLowerCase();
            if (text.contains("upgrade")) {
                upgradesIndex = i;
                break;
            }
        }

        while (upgradesIndex > 0 && lines.get(upgradesIndex - 1).getString().trim().isEmpty()) {
            upgradesIndex--;
        }

        if (!stack.has(AEComponents.WIRELESS_LINK_TARGET) && stack.is(TagKey.create(Registries.ITEM, Identifier.parse("constructionstick:construction_sticks")))) {
            lines.add(upgradesIndex++, Component.translatable("tooltip.appliedsticks.unlinked")
                    .withStyle(ChatFormatting.AQUA));
        } else {
            GlobalPos globalPos = stack.get(AEComponents.WIRELESS_LINK_TARGET);
            if (globalPos != null) {
                BlockPos pos = globalPos.pos();
                String dim = globalPos.dimension().identifier().toString();

                lines.add(upgradesIndex++, Component.translatable("tooltip.appliedsticks.linked")
                        .withStyle(ChatFormatting.AQUA));
                lines.add(upgradesIndex++, Component.literal(dim).withStyle(ChatFormatting.GREEN));
                lines.add(upgradesIndex++, Component.literal(" [" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + "]")
                        .withStyle(ChatFormatting.GREEN));
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExtractBlockOutlineRenderStateEvent(ExtractBlockOutlineRenderStateEvent event) {
        // Construction Sticks adds its own (black) preview renderer. For an AE2-linked stick,
        // drop it so it cannot draw over our blue preview.
        if (event.getCamera().entity() instanceof Player player) {
            ItemStack held = StickUtil.holdingStick(player);
            if (held != null && held.has(AEComponents.WIRELESS_LINK_TARGET)) {
                event.getCustomRenderers().removeIf(r ->
                        r.getClass().getName().startsWith("mrbysco.constructionstick."));
            }
        }
        event.addCustomRenderer(new PreviewRender(event.getHitResult(), event.getCamera()));
    }

    private static StickJob stickJob;
    private static BlockHitResult lastLinkedTarget;
    public static Set<BlockPos> undoBlocks;

    private static class PreviewRender implements CustomBlockOutlineRenderer {
        private final BlockHitResult target;
        private final Camera camera;

        public PreviewRender(BlockHitResult hitResult, Camera camera) {
            this.target = hitResult;
            this.camera = camera;
        }

        @Override
        public boolean render(BlockOutlineRenderState renderState, SubmitNodeCollector collector,
                              PoseStack poseStack, LevelRenderState levelRenderState) {
            Entity entity = camera.entity();
            if (!(entity instanceof Player player)) return false;
            Set<BlockPos> blocks;
            float colorR = 0, colorG = 0, colorB = 0;

            ItemStack stick = StickUtil.holdingStick(player);
            if (stick == null) return false;

            if (!KeybindHandler.KEY_SHOW_PREVIOUS.isDown()) {
                if (stickJob == null || !compareRTR(stickJob.blockHitResult, target) || !(stickJob.stick.equals(stick))
                        || stickJob.blockCount() < 2) {
                    stickJob = ItemStick.getStickJob(player, player.level(), target, stick);
                }
                blocks = stickJob.getBlockPositions();
            } else {
                blocks = undoBlocks;
                colorG = 1;
            }

            if (stick.has(AEComponents.WIRELESS_LINK_TARGET)) {
                // Server positions belong to the previous target until the next packet arrives
                if (lastLinkedTarget == null || !compareRTR(lastLinkedTarget, target)) {
                    ClientStickJobHandler.clear();
                    lastLinkedTarget = target;
                }
                Set<BlockPos> linked = ClientStickJobHandler.getPositions();
                // Keep the local preview as a fallback so a linked stick is always blue, never black
                if (linked != null && !linked.isEmpty()) blocks = linked;
                colorR = 0;
                colorG = 0;
                colorB = 1.0F;
            }

            if (blocks == null || blocks.isEmpty()) return false;

            double d0 = camera.position().x();
            double d1 = camera.position().y();
            double d2 = camera.position().z();

            for (BlockPos block : blocks) {
                AABB aabb = new AABB(block).move(-d0, -d1, -d2);
                collector.submitShapeOutline(poseStack, Shapes.create(aabb), RenderTypes.lines(),
                        ARGB.colorFromFloat(0.4F, colorR, colorG, colorB), 2F, renderState.isTranslucent());
            }

            return true;
        }

        public static void reset() {
            stickJob = null;
        }

        private static boolean compareRTR(BlockHitResult rtr1, BlockHitResult rtr2) {
            return rtr1.getBlockPos().equals(rtr2.getBlockPos()) && rtr1.getDirection().equals(rtr2.getDirection());
        }
    }
}
