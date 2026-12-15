package dev.stagecraft.mod;

import dev.stagecraft.core.Model.Profile;
import dev.stagecraft.net.SkinPayloads;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/**
 * PNG skins live in &lt;world&gt;/stagecraft/skins/&lt;name&gt;.png and are drawn by the client mod, so they work
 * offline and need no Mojang account. A character wears one when its skin is "file:name" (a name ending in
 * _slim uses the slim arm model). Anything else is looked up as a player name.
 */
final class Skins {
    private Skins() {}
    static final String PREFIX = "file:";
    private static final Map<UUID, List<byte[]>> uploads = new HashMap<>();

    static void register() {
        PayloadTypeRegistry.playS2C().register(SkinPayloads.Data.TYPE, SkinPayloads.Data.CODEC);
        PayloadTypeRegistry.playS2C().register(SkinPayloads.Assign.TYPE, SkinPayloads.Assign.CODEC);
        PayloadTypeRegistry.playC2S().register(SkinPayloads.Upload.TYPE, SkinPayloads.Upload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SkinPayloads.Upload.TYPE, (payload, context) ->
            context.server().execute(() -> receive(context.player(), payload)));
    }

    static Path dir() { return Stage.get().store.root().resolve("skins"); }
    static Path file(String name) { return dir().resolve(Store.safe(name) + ".png"); }
    static boolean exists(String name) {
        try { return name.matches("[A-Za-z0-9_-]{1,48}") && Files.exists(file(name)); } catch (RuntimeException e) { return false; }
    }
    static List<String> list() {
        try (Stream<Path> s = Files.exists(dir()) ? Files.list(dir()) : Stream.empty()) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".png"))
                .map(n -> n.substring(0, n.length() - 4)).sorted().toList();
        } catch (IOException e) { return List.of(); }
    }
    /** "file:x" for a saved PNG named x, or null when the text should be a player name. */
    static String resolve(String value) {
        String name = value.startsWith(PREFIX) ? value.substring(PREFIX.length()) : value;
        if (exists(name)) return PREFIX + name;
        if (value.startsWith(PREFIX)) throw new IllegalStateException("No skin PNG named " + name
            + (list().isEmpty() ? " (none uploaded yet)" : ". Have: " + String.join(", ", list())));
        return null;
    }

    /** Saves a validated PNG and shows it to everyone. */
    static void save(String name, byte[] png) {
        String problem = SkinPayloads.check(png);
        if (problem != null) throw new IllegalArgumentException(problem);
        try {
            Files.createDirectories(dir());
            Path tmp = dir().resolve(Store.safe(name) + ".tmp");
            Files.write(tmp, png);
            Files.move(tmp, file(name), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { throw new IllegalStateException("Could not save skin: " + e.getMessage(), e); }
        for (ServerPlayer p : Stage.get().server.getPlayerList().getPlayers()) sendData(p, name);
    }

    private static void receive(ServerPlayer from, SkinPayloads.Upload u) {
        if (Stage.get() == null || !from.hasPermissions(2)) return;
        List<byte[]> pieces = uploads.computeIfAbsent(from.getUUID(), k -> new ArrayList<>());
        if (u.index() == 0) pieces.clear();
        if (u.index() != pieces.size() || u.count() > 8) { pieces.clear(); return; }
        pieces.add(u.data());
        if (pieces.size() < u.count()) return;
        java.io.ByteArrayOutputStream all = new java.io.ByteArrayOutputStream();
        pieces.forEach(all::writeBytes);
        pieces.clear();
        try {
            save(u.name(), all.toByteArray());
            from.displayClientMessage(net.minecraft.network.chat.Component.literal("Skin saved: " + u.name()), true);
        } catch (RuntimeException e) {
            from.sendSystemMessage(net.minecraft.network.chat.Component.literal("Skin not saved: " + e.getMessage()));
        }
    }

    private static void sendData(ServerPlayer to, String name) {
        if (!ServerPlayNetworking.canSend(to, SkinPayloads.Data.TYPE) || !exists(name)) return;
        try { ServerPlayNetworking.send(to, new SkinPayloads.Data(name, Files.readAllBytes(file(name)))); }
        catch (IOException | RuntimeException ignored) {}
    }
    private static void sendAssign(ServerPlayer to, Profile p) {
        if (ServerPlayNetworking.canSend(to, SkinPayloads.Assign.TYPE))
            ServerPlayNetworking.send(to, new SkinPayloads.Assign(p.id, p.skin != null && p.skin.startsWith(PREFIX) ? p.skin.substring(PREFIX.length()) : ""));
    }

    /** Tell everyone what this character wears now. */
    static void announce(Profile p) {
        Stage s = Stage.get();
        for (ServerPlayer to : s.server.getPlayerList().getPlayers()) {
            if (p.skin != null && p.skin.startsWith(PREFIX)) sendData(to, p.skin.substring(PREFIX.length()));
            sendAssign(to, p);
        }
    }
    /** Everything a newly joined player needs to see the current cast correctly. */
    static void sendAll(ServerPlayer to) {
        Stage s = Stage.get();
        Set<String> sent = new HashSet<>();
        for (Profile p : s.project.bots.values()) {
            if (p.skin == null || !p.skin.startsWith(PREFIX)) continue;
            String name = p.skin.substring(PREFIX.length());
            if (sent.add(name)) sendData(to, name);
            sendAssign(to, p);
        }
    }
}
