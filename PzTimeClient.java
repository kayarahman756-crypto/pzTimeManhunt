
package com.pzteam.pztimemanhunt.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public final class PzTimeClient implements ClientModInitializer {

    private static KeyMapping freezeKey;
    private static KeyMapping rewindKey;

    private static boolean timeFrozen = false;
    private static long freezeFadeStart = 0;

    private static String penaltyText = "";
    private static long penaltyUntil = 0;

    @Override
    public void onInitializeClient() {

        KeyMapping.Category category =
            KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath("pztimemanhunt", "controls")
            );

        freezeKey = KeyMappingHelper.registerKeyMapping(
            new KeyMapping(
                "key.pztimemanhunt.freeze",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_B,
                category
            )
        );

        rewindKey = KeyMappingHelper.registerKeyMapping(
            new KeyMapping(
                "key.pztimemanhunt.rewind",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_V,
                category
            )
        );

        PayloadTypeRegistry.playS2C().register(
            EffectPayload.TYPE,
            EffectPayload.CODEC
        );

        ClientPlayNetworking.registerGlobalReceiver(
            EffectPayload.TYPE,
            (payload, context) -> handleEffect(payload.code())
        );

        HudElementRegistry.attachElementAfter(
            VanillaHudElements.MISC_OVERLAYS,
            Identifier.fromNamespaceAndPath(
                "pztimemanhunt",
                "time_and_penalty_overlay"
            ),
            PzTimeClient::renderHud
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (freezeKey.consumeClick()) send(client, "freeze");
            while (rewindKey.consumeClick()) send(client, "rewind");
        });
    }

    private static void handleEffect(int code) {

        switch (code) {

            case 1 -> {
                timeFrozen = true;
                freezeFadeStart = 0;
            }

            case 2 -> {
                timeFrozen = false;
                freezeFadeStart = System.currentTimeMillis();
            }

            case 10 ->
                showPenalty("KARANLIK ÇÖKTÜ! (Körlük: 10 saniye)");

            case 11 ->
                showPenalty("HAREKETLERİN YAVAŞLADI! (15 saniye)");

            case 12 ->
                showPenalty("ZIPLAMA YETENEĞİN KİLİTLENDİ! (10 saniye)");

            case 13 ->
                showPenalty("KONUMUN AÇIĞA ÇIKTI! (5 saniye)");

            case 14 ->
                showPenalty("YETENEKLERİN 1 DAKİKALIĞINA KİLİTLENDİ!");
        }
    }

    private static void showPenalty(String text) {
        penaltyText = text;
        penaltyUntil = System.currentTimeMillis() + 3500L;
    }

    private static void renderHud(
        GuiGraphicsExtractor graphics,
        net.minecraft.client.DeltaTracker deltaTracker
    ) {

        Minecraft client = Minecraft.getInstance();

        if (client.player == null) return;

        long now = System.currentTimeMillis();

        int width = graphics.guiWidth();
        int height = graphics.guiHeight();

        float alpha = 0f;

        if (timeFrozen) {
            alpha = 0.12f;
        } else if (freezeFadeStart > 0) {

            long elapsed = now - freezeFadeStart;

            if (elapsed < 650L) {
                alpha = 0.12f * (1f - elapsed / 650f);
            } else {
                freezeFadeStart = 0;
            }
        }

        if (alpha > 0.001f) {

            int a = Math.min(
                255,
                Math.max(0, (int)(alpha * 255))
            );

            int color = (a << 24) | 0x00B8FF55;

            int band = Math.max(
                28,
                Math.min(width, height) / 5
            );

            graphics.fill(0, 0, width, band / 3, color);
            graphics.fill(0, height - band / 3, width, height, color);
            graphics.fill(0, 0, band / 3, height, color);
            graphics.fill(width - band / 3, 0, width, height, color);

            int softer =
                (Math.max(0, a / 2) << 24) | 0x0000A83A;

            graphics.fill(0, 0, band, band, softer);
            graphics.fill(width - band, 0, width, band, softer);
            graphics.fill(0, height - band, band, height, softer);
            graphics.fill(width - band, height - band, width, height, softer);
        }

        if (!penaltyText.isEmpty() && now < penaltyUntil) {

            graphics.centeredText(
                client.font,
                Component.literal(penaltyText),
                width / 2,
                height / 2 + 42,
                0xFFFF5555
            );

        } else if (now >= penaltyUntil) {
            penaltyText = "";
        }
    }

    private static void send(Minecraft client, String ability) {

        if (client.player == null || client.getConnection() == null) {
            return;
        }

        client.getConnection().sendCommand(
            "pztime use " + ability
        );
    }
}

