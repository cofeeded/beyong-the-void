package com.beyondthevoid.client;

import com.beyondthevoid.BeyondTheVoid;
import com.beyondthevoid.worldgen.RealityStyles;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.level.material.FogType;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import com.mojang.blaze3d.shaders.FogShape;
import org.joml.Vector3f;

/**
 * First-pass BeyondTheVoid atmospheric fog for vanilla terrain rendering.
 * It tints distance fog per saved reality and increases its strength while the
 * camera looks down into the abyss. Shader and Distant Horizons integration must
 * still be checked in-game because those renderers may use their own fog pipeline.
 */
@Mod.EventBusSubscriber(modid = BeyondTheVoid.MOD_ID, value = Dist.CLIENT)
public final class RealityFogEvents {
    private RealityFogEvents() {}

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientFogState.setStyleId(-1);
    }

    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        int styleId = ClientFogState.getStyleId();
        if (styleId < 0 || event.getCamera().getFluidInCamera() != FogType.NONE) return;

        RealityStyles.FogProfile fog = RealityStyles.fogProfile(styleId);
        Vector3f look = event.getCamera().getLookVector();
        float downward = clamp(-look.y, 0.0f, 1.0f);
        float bottomAmount = smoothstep(0.12f, 0.92f, downward) * fog.downwardStrength;
        float blend = clamp(0.50f + bottomAmount * 0.18f, 0.0f, 0.82f);

        // The tint is deliberately bright enough to remain visible with common shaders,
        // while preserving variation between saved world palettes.
        float targetR = fogChannel(fog.red);
        float targetG = fogChannel(fog.green);
        float targetB = fogChannel(fog.blue);
        event.setRed(lerp(event.getRed(), targetR, blend));
        event.setGreen(lerp(event.getGreen(), targetG, blend));
        event.setBlue(lerp(event.getBlue(), targetB, blend));
    }

    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        int styleId = ClientFogState.getStyleId();
        if (styleId < 0 || event.getType() != FogType.NONE) return;
        if (event.getMode() != FogRenderer.FogMode.FOG_TERRAIN) return;

        RealityStyles.FogProfile fog = RealityStyles.fogProfile(styleId);
        Vector3f look = event.getCamera().getLookVector();
        float downward = smoothstep(0.12f, 0.95f, clamp(-look.y, 0.0f, 1.0f));
        float abyssStrength = downward * fog.downwardStrength;

        int renderChunks = Minecraft.getInstance().options.getEffectiveRenderDistance();
        float viewDistance = Math.max(48.0f, renderChunks * 16.0f);

        // Normal horizon fade hides the hard end of vanilla chunk visibility.
        // Looking down pulls the fog closer, suggesting a deep, colored fog sea below.
        float nearRatio = 0.64f - 0.20f * abyssStrength;
        float farRatio = 0.97f - 0.18f * abyssStrength;
        float near = Math.max(8.0f, viewDistance * nearRatio);
        float far = Math.max(near + 16.0f, viewDistance * farRatio);

        event.setNearPlaneDistance(near);
        event.setFarPlaneDistance(far);
        event.setFogShape(FogShape.SPHERE);
        event.setCanceled(true);
    }

    private static float smoothstep(float edge0, float edge1, float value) {
        float t = clamp((value - edge0) / (edge1 - edge0), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float fogChannel(float paletteValue) {
        // Lift the darkest palettes so fog remains readable with shader packs.
        return clamp(0.34f + paletteValue * 0.66f, 0.0f, 1.0f);
    }

    private static float lerp(float from, float to, float amount) {
        return from + (to - from) * amount;
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
