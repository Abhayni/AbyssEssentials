package com.abysslauncher.essentials.auth;

import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.util.Identifier;

/** Dual-Source Abyss Auth Bridge client handler (MC 1.20.4 overlay). */
public final class AbyssServerAuthClient {
    private static final Identifier CH_V1 = new Identifier("abyss", "auth");
    private static final Identifier CH_LAUNCHER = new Identifier("abyss", "auth_launcher");
    private static final Identifier CH_MOD = new Identifier("abyss", "auth_mod");
    private static volatile boolean registered = false;

    private AbyssServerAuthClient() {}

    public static void registerClientHooks() {
        if (registered) return;
        registered = true;
        register(CH_V1, false, "mod");
        register(CH_LAUNCHER, true, "launcher");
        register(CH_MOD, true, "mod");
    }

    private static void register(Identifier channel, boolean isV2, String sourceMethod) {
        ClientPlayNetworking.registerGlobalReceiver(channel, (client, handler, buf, responseSender) -> {
            int len = buf.readableBytes();
            if (len <= 0 || len > AbyssServerAuthProtocol.MAX_PACKET_BYTES) return;
            byte[] raw = new byte[len];
            buf.readBytes(raw);
            String mcUsername = client.getSession() != null ? client.getSession().getUsername() : "";
            String mcUuid = client.getSession() != null && client.getSession().getUuidOrNull() != null
                    ? client.getSession().getUuidOrNull().toString() : "";
            CompletableFuture.runAsync(() -> {
                byte[] reply = isV2
                        ? AbyssServerAuthProtocol.answerV2Challenge(raw, sourceMethod, mcUsername, mcUuid)
                        : AbyssServerAuthProtocol.answerChallenge(raw, mcUsername, mcUuid);
                client.execute(() -> {
                    try {
                        if (client.getNetworkHandler() != null && ClientPlayNetworking.canSend(channel)) {
                            PacketByteBuf out = PacketByteBufs.create();
                            out.writeBytes(reply);
                            ClientPlayNetworking.send(channel, out);
                        }
                    } catch (IllegalStateException ignored) {}
                });
            });
        });
    }
}
