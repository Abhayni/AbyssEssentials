package com.abysslauncher.essentials.auth;

import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/**
 * Automatic Paper AbyssAuth challenge-response handler (MC 1.21.1 - 1.21.11).
 * Uses the player's existing PortalSession (from Abyss Launcher or in-game login).
 */
public final class AbyssServerAuthClient {
    private static volatile boolean registered = false;

    private AbyssServerAuthClient() {}

    public static void registerClientHooks() {
        if (registered) return;
        registered = true;
        PayloadTypeRegistry.playS2C().register(AuthPayload.ID, AuthPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(AuthPayload.ID, AuthPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(AuthPayload.ID, (payload, context) -> {
            byte[] raw = payload.data();
            if (raw == null || raw.length == 0 || raw.length > AbyssServerAuthProtocol.MAX_PACKET_BYTES) return;
            MinecraftClient client = context.client();
            String mcUsername = client.getSession() != null ? client.getSession().getUsername() : "";
            String mcUuid = client.getSession() != null && client.getSession().getUuidOrNull() != null
                    ? client.getSession().getUuidOrNull().toString() : "";
            CompletableFuture.runAsync(() -> {
                byte[] reply = AbyssServerAuthProtocol.answerChallenge(raw, mcUsername, mcUuid);
                client.execute(() -> {
                    try {
                        if (client.getNetworkHandler() != null && ClientPlayNetworking.canSend(AuthPayload.ID)) {
                            ClientPlayNetworking.send(new AuthPayload(reply));
                        }
                    } catch (IllegalStateException ignored) {
                        // Player disconnected before ticket fetch completed.
                    }
                });
            });
        });
    }

    public record AuthPayload(byte[] data) implements CustomPayload {
        public static final CustomPayload.Id<AuthPayload> ID =
                new CustomPayload.Id<>(Identifier.of("abyss", "auth"));
        public static final PacketCodec<PacketByteBuf, AuthPayload> CODEC = PacketCodec.ofStatic(
                (buf, payload) -> {
                    if (payload.data != null && payload.data.length > 0) {
                        buf.writeBytes(payload.data);
                    }
                },
                buf -> {
                    int len = buf.readableBytes();
                    if (len <= 0 || len > AbyssServerAuthProtocol.MAX_PACKET_BYTES) {
                        if (len > 0) buf.skipBytes(len);
                        return new AuthPayload(new byte[0]);
                    }
                    byte[] out = new byte[len];
                    buf.readBytes(out);
                    return new AuthPayload(out);
                }
        );

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }
}
