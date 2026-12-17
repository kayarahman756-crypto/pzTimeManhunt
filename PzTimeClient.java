
package com.pzteam.pztimemanhunt.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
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
    private static long freezeFadeStart = 0L;

    private static String penaltyText = "";
    private static long penaltyUntil = 0L;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category =
                KeyMapping.Category.register(
                        Identifier.fromNamespaceAndPath(
                                "pztimemanhunt", "controls"
                        )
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
                (payload, context) ->
                        context.client().execute(
                                () -> handleEffect(payload.code())
                        )
        );

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.MISC_OVERLAYS,
                Identifier.fromNamespaceAndPath(
                        "pztimemanhunt", "time_and_penalty_overlay"
                ),
                PzTimeClient::renderHud
        );

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (freezeKey.consumeClick()) {
                send(client, "freeze");
            }

            while (rewindKey.consumeClick()) {
                send(client, "rewind");
            }
        });
    }

    private static void handleEffect(int code) {
        switch (code) {
            case 1 -> {
                timeFrozen = true;
                freezeFadeStart = 0L;
            }

            case 2 -> {
                timeFrozen = false;
                freezeFadeStart = System.currentTimeMillis();
            }

            case 10 -> showPenalty(
                    "KARANLIK ??KT?! K?RL?K: 10 SAN?YE"
            );

            case 11 -> showPenalty(
                    "HAREKETLER?N YAVA?LADI! 15 SAN?YE"
            );

            case 12 -> showPenalty(
                    "ZIPLAMA YETENE??N K?L?TLEND?! 10 SAN?YE"
            );

            case 13 -> showPenalty(
                    "KONUMUN A?I?A ?IKTI! 5 SAN?YE"
            );

            case 14 -> showPenalty(
                    "YETENEKLER?N 1 DAK?KALI?INA K?L?TLEND?!"
            );
        }
    }

    private static void showPenalty(String text) {
        penaltyText = text;
        penaltyUntil = System.currentTimeMillis() + 3_500L;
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
        } else if (freezeFadeStart > 0
                && now - freezeFadeStart < 650L) {

            alpha = 0.12f * (
                    1f - (now - freezeFadeStart) / 650f
            );
        } else {
            freezeFadeStart = 0L;
        }

        if (alpha > 0.001f) {
            int a = Math.min(
                    255,
                    Math.max(0, (int) (alpha * 255))
            );

            int green = (a << 24) | 0x00B8FF55;
            int soft = (Math.max(0, a / 2) << 24) | 0x0000A83A;

            int band = Math.max(
                    28,
                    Math.min(width, height) / 5
            );

            graphics.fill(0, 0, width, band / 3, green);
            graphics.fill(
                    0, height - band / 3,
                    width, height, green
            );

            graphics.fill(0, 0, band / 3, height, green);
            graphics.fill(
                    width - band / 3, 0,
                    width, height, green
            );

            graphics.fill(0, 0, band, band, soft);
            graphics.fill(
                    width - band, 0,
                    width, band, soft
            );

            graphics.fill(
                    0, height - band,
                    band, height, soft
            );

            graphics.fill(
                    width - band, height - band,
                    width, height, soft
            );
        }

        if (!penaltyText.isEmpty()) {
            if (now < penaltyUntil) {
                graphics.centeredText(
                        client.font,
                        Component.literal(penaltyText),
                        width / 2,
                        height / 2 + 42,
                        0xFFFF5555
                );
            } else {
                penaltyText = "";
            }
        }
    }

    private static void send(
            Minecraft client,
            String ability
    ) {
        if (client.player == null
                || client.getConnection() == null) {
            return;
        }

        client.getConnection().sendCommand(
                "pztime use " + ability
        );
    }
}

