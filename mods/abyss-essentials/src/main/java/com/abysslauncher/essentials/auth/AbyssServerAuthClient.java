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
 * Dual-Source Abyss Auth Bridge client handler (MC 1.21.1 - 1.21.11).
 * Handles:
 *   - abyss:auth          (v1 standalone Paper AbyssAuth)
 *   - abyss:auth_launcher (v2 Velocity Launcher credential bridge)
 *   - abyss:auth_mod      (v2 Velocity Mod credential bridge)
 */
public final class AbyssServerAuthClient {
    private static volatile boolean registered = false;

    private AbyssServerAuthClient() {}

    public static void registerClientHooks() {
        if (registered) return;
        registered = true;

        // Legacy v1 channel (standalone Paper AbyssAuth)
        PayloadTypeRegistry.playS2C().register(AuthPayload.ID, AuthPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(AuthPayload.ID, AuthPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(AuthPayload.ID, (payload, context) ->
                dispatch(context.client(), payload.data(), AuthPayload.ID, false, "mod"));

        // Dual-source v2 channels (Velocity AbyssVelocityAuth)
        PayloadTypeRegistry.playS2C().register(LauncherAuthPayload.ID, LauncherAuthPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(LauncherAuthPayload.ID, LauncherAuthPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(LauncherAuthPayload.ID, (payload, context) ->
                dispatch(context.client(), payload.data(), LauncherAuthPayload.ID, true, "launcher"));

        PayloadTypeRegistry.playS2C().register(ModAuthPayload.ID, ModAuthPayload.CODEC);
        PayloadTypeRegistry.playC2S().register(ModAuthPayload.ID, ModAuthPayload.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(ModAuthPayload.ID, (payload, context) ->
                dispatch(context.client(), payload.data(), ModAuthPayload.ID, true, "mod"));
    }

    private static <T extends CustomPayload> void dispatch(
            MinecraftClient client, byte[] raw, CustomPayload.Id<T> id, boolean isV2, String sourceMethod
    ) {
        if (raw == null || raw.length == 0 || raw.length > AbyssServerAuthProtocol.MAX_PACKET_BYTES) return;
        String mcUsername = client.getSession() != null ? client.getSession().getUsername() : "";
        String mcUuid = client.getSession() != null && client.getSession().getUuidOrNull() != null
                ? client.getSession().getUuidOrNull().toString() : "";
        CompletableFuture.runAsync(() -> {
            byte[] reply = isV2
                    ? AbyssServerAuthProtocol.answerV2Challenge(raw, sourceMethod, mcUsername, mcUuid)
                    : AbyssServerAuthProtocol.answerChallenge(raw, mcUsername, mcUuid);
            client.execute(() -> {
                try {
                    if (client.getNetworkHandler() != null && ClientPlayNetworking.canSend(id)) {
                        if (id.equals(LauncherAuthPayload.ID)) ClientPlayNetworking.send(new LauncherAuthPayload(reply));
                        else if (id.equals(ModAuthPayload.ID)) ClientPlayNetworking.send(new ModAuthPayload(reply));
                        else ClientPlayNetworking.send(new AuthPayload(reply));
                    }
                } catch (IllegalStateException ignored) {}
            });
        });
    }

    private static byte[] readBounded(PacketByteBuf buf) {
        int len = buf.readableBytes();
        if (len <= 0 || len > AbyssServerAuthProtocol.MAX_PACKET_BYTES) {
            if (len > 0) buf.skipBytes(len);
            return new byte[0];
        }
        byte[] out = new byte[len];
        buf.readBytes(out);
        return out;
    }

    private static void writeBounded(PacketByteBuf buf, byte[] data) {
        if (data != null && data.length > 0) buf.writeBytes(data);
    }

    public record AuthPayload(byte[] data) implements CustomPayload {
        public static final CustomPayload.Id<AuthPayload> ID = new CustomPayload.Id<>(Identifier.of("abyss", "auth"));
        public static final PacketCodec<PacketByteBuf, AuthPayload> CODEC = PacketCodec.ofStatic(
                (b, p) -> writeBounded(b, p.data), b -> new AuthPayload(readBounded(b)));
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record LauncherAuthPayload(byte[] data) implements CustomPayload {
        public static final CustomPayload.Id<LauncherAuthPayload> ID = new CustomPayload.Id<>(Identifier.of("abyss", "auth_launcher"));
        public static final PacketCodec<PacketByteBuf, LauncherAuthPayload> CODEC = PacketCodec.ofStatic(
                (b, p) -> writeBounded(b, p.data), b -> new LauncherAuthPayload(readBounded(b)));
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }

    public record ModAuthPayload(byte[] data) implements CustomPayload {
        public static final CustomPayload.Id<ModAuthPayload> ID = new CustomPayload.Id<>(Identifier.of("abyss", "auth_mod"));
        public static final PacketCodec<PacketByteBuf, ModAuthPayload> CODEC = PacketCodec.ofStatic(
                (b, p) -> writeBounded(b, p.data), b -> new ModAuthPayload(readBounded(b)));
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
}
