package dev.stagecraft.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Server to client: JSON describing what the screens and HUD show. Clients answer with ordinary commands. */
public record StatePayload(String json) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<StatePayload> TYPE =
        new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("stagecraft", "state"));
    public static final StreamCodec<RegistryFriendlyByteBuf, StatePayload> CODEC =
        ByteBufCodecs.stringUtf8(262144).map(StatePayload::new, StatePayload::json).cast();

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
