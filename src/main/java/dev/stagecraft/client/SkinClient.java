package dev.stagecraft.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.stagecraft.net.SkinPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.PlayerSkin;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/** Draws PNG skins sent by the server, and uploads PNGs from this computer. */
public final class SkinClient {
    private SkinClient() {}
    private static final Logger LOG = LoggerFactory.getLogger("stagecraft");
    private static final Map<String, ResourceLocation> textures = new HashMap<>();
    private static final Map<UUID, String> worn = new HashMap<>();

    /** Skins you can pick from: PNGs in this folder of your game directory. */
    public static Path folder() { return Minecraft.getInstance().gameDirectory.toPath().resolve("stagecraft_skins"); }

    static void register() {
        ClientPlayNetworking.registerGlobalReceiver(SkinPayloads.Data.TYPE, (payload, context) ->
            context.client().execute(() -> load(payload.name(), payload.png())));
        ClientPlayNetworking.registerGlobalReceiver(SkinPayloads.Assign.TYPE, (payload, context) ->
            context.client().execute(() -> {
                try {
                    UUID id = UUID.fromString(payload.uuid());
                    if (payload.skin().isEmpty()) worn.remove(id); else worn.put(id, payload.skin());
                } catch (IllegalArgumentException ignored) {}
            }));
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((h, c) ->
            c.execute(SkinClient::clear));
    }

    private static void clear() {
        textures.values().forEach(Minecraft.getInstance().getTextureManager()::release);
        textures.clear();
        worn.clear();
    }

    private static void load(String name, byte[] png) {
        try (NativeImage image = NativeImage.read(new ByteArrayInputStream(png))) {
            var manager = Minecraft.getInstance().getTextureManager();
            ResourceLocation old = textures.get(name);
            if (old != null) manager.release(old);
            // a new location each time, so a replaced skin is never served from a cached copy
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath("stagecraft", "skins/" + name.toLowerCase(Locale.ROOT) + "_" + System.nanoTime());
            manager.register(id, new DynamicTexture(image));
            textures.put(name, id);
        } catch (IOException | RuntimeException e) {
            LOG.warn("Could not read skin {}: {}", name, e.toString());
        }
    }

    /** Called by the player-info mixin: the custom skin for this player, or the given one. */
    public static PlayerSkin override(UUID player, PlayerSkin normal) {
        String name = worn.get(player);
        ResourceLocation tex = name == null ? null : textures.get(name);
        if (tex == null) return normal;
        PlayerSkin.Model model = name.endsWith("_slim") ? PlayerSkin.Model.SLIM : PlayerSkin.Model.WIDE;
        return new PlayerSkin(tex, null, normal.capeTexture(), normal.elytraTexture(), model, true);
    }
    /** Test and debugging aid. */
    static boolean wears(UUID player) { return worn.containsKey(player) && textures.containsKey(worn.get(player)); }

    public static List<String> localFiles() {
        try (Stream<Path> s = Files.exists(folder()) ? Files.list(folder()) : Stream.empty()) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.toLowerCase(Locale.ROOT).endsWith(".png")).sorted().toList();
        } catch (IOException e) { return List.of(); }
    }
    /** "My Skin (2).PNG" becomes "My_Skin_2". */
    static String nameFor(Path file) {
        String n = file.getFileName().toString().replaceAll("(?i)\\.png$", "").replaceAll("[^A-Za-z0-9_-]+", "_").replaceAll("^_+|_+$", "");
        return (n.isEmpty() ? "skin" : n.length() > 48 ? n.substring(0, 48) : n);
    }

    /** Sends the file to the server (in pieces) and returns the name it will be saved under, or null with a reason in chat. */
    static String upload(Path file) {
        try {
            byte[] bytes = Files.readAllBytes(file);
            String problem = SkinPayloads.check(bytes);
            if (problem != null) { say(file.getFileName() + ": " + problem); return null; }
            String name = nameFor(file);
            int count = (bytes.length + SkinPayloads.CHUNK - 1) / SkinPayloads.CHUNK;
            for (int i = 0; i < count; i++)
                ClientPlayNetworking.send(new SkinPayloads.Upload(name, i, count,
                    Arrays.copyOfRange(bytes, i * SkinPayloads.CHUNK, Math.min(bytes.length, (i + 1) * SkinPayloads.CHUNK))));
            return name;
        } catch (IOException e) {
            say("Could not read " + file + ": " + e.getMessage());
            return null;
        }
    }
    private static void say(String s) {
        var p = Minecraft.getInstance().player;
        if (p != null) p.displayClientMessage(net.minecraft.network.chat.Component.literal(s), false);
    }
}
