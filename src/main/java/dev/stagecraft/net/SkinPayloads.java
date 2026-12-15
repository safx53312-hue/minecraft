package dev.stagecraft.net;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Custom skins: the PNG bytes go to every client, then each character is told which one to wear. */
public final class SkinPayloads {
    private SkinPayloads() {}
    /** Skin PNGs are tiny; refuse anything bigger. */
    public static final int MAX_BYTES = 120_000;
    /** The client-to-server packet limit is 32 KiB, so uploads are sent in pieces of this size. */
    public static final int CHUNK = 30_000;

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> kind(String id) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("stagecraft", id));
    }

    /** Server to client: the picture for one skin name (sent again if it is replaced). */
    public record Data(String name, byte[] png) implements CustomPacketPayload {
        public static final Type<Data> TYPE = kind("skin_data");
        public static final StreamCodec<RegistryFriendlyByteBuf, Data> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Data::name, ByteBufCodecs.byteArray(MAX_BYTES), Data::png, Data::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Server to client: this character wears that skin ("" puts back its normal one). */
    public record Assign(String uuid, String skin) implements CustomPacketPayload {
        public static final Type<Assign> TYPE = kind("skin_assign");
        public static final StreamCodec<RegistryFriendlyByteBuf, Assign> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Assign::uuid, ByteBufCodecs.STRING_UTF8, Assign::skin, Assign::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client to server: one piece of a skin file. */
    public record Upload(String name, int index, int count, byte[] data) implements CustomPacketPayload {
        public static final Type<Upload> TYPE = kind("skin_upload");
        public static final StreamCodec<RegistryFriendlyByteBuf, Upload> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Upload::name, ByteBufCodecs.VAR_INT, Upload::index,
            ByteBufCodecs.VAR_INT, Upload::count, ByteBufCodecs.byteArray(CHUNK), Upload::data, Upload::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** True if the bytes are a 64x64 PNG (the only skin layout supported). */
    public static String check(byte[] b) {
        if (b.length < 33 || b.length > MAX_BYTES) return "A skin PNG must be under " + MAX_BYTES / 1000 + " KB";
        byte[] sig = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10};
        for (int i = 0; i < 8; i++) if (b[i] != sig[i]) return "That is not a PNG file";
        int w = ((b[16] & 255) << 24) | ((b[17] & 255) << 16) | ((b[18] & 255) << 8) | (b[19] & 255);
        int h = ((b[20] & 255) << 24) | ((b[21] & 255) << 16) | ((b[22] & 255) << 8) | (b[23] & 255);
        if (w != 64 || h != 64) return "Skins must be 64x64 pixels (this one is " + w + "x" + h + ")";
        return null;
    }
}
