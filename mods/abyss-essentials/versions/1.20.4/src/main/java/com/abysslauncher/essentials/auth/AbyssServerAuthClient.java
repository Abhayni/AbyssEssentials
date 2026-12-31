package com.abysslauncher.essentials.auth;

import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/**
 * Automatic Paper AbyssAuth challenge-response handler (MC 1.20.4 overlay).
 */
public final class AbyssServerAuthClient {
    private static final Identifier CHANNEL = new Identifier("abyss", "auth");
    private static volatile boolean registered = false;

    private AbyssServerAuthClient() {}

    public static void registerClientHooks() {
        if (registered) return;
        registered = true;
        ClientPlayNetworking.registerGlobalReceiver(CHANNEL, (client, handler, buf, responseSender) -> {
            int len = buf.readableBytes();
            if (len <= 0 || len > AbyssServerAuthProtocol.MAX_PACKET_BYTES) return;
            byte[] raw = new byte[len];
            buf.readBytes(raw);
            String mcUsername = client.getSession() != null ? client.getSession().getUsername() : "";
            String mcUuid = client.getSession() != null && client.getSession().getUuidOrNull() != null
                    ? client.getSession().getUuidOrNull().toString() : "";
            CompletableFuture.runAsync(() -> {
                byte[] reply = AbyssServerAuthProtocol.answerChallenge(raw, mcUsername, mcUuid);
                client.execute(() -> {
                    try {
                        if (client.getNetworkHandler() != null && ClientPlayNetworking.canSend(CHANNEL)) {
                            PacketByteBuf out = PacketByteBufs.create();
                            out.writeBytes(reply);
                            ClientPlayNetworking.send(CHANNEL, out);
                        }
                    } catch (IllegalStateException ignored) {
                        // Player disconnected before ticket fetch completed.
                    }
                });
            });
        });
    }
}
