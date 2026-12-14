package smp.specialty;

import com.google.gson.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public class State {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public Map<UUID, PlayerData> players = new HashMap<>();
    public Set<String> issuedRelics = new HashSet<>();
    public boolean started = false;

    private static Path file(MinecraftServer server) {
        return server.getSavePath(WorldSavePath.ROOT).resolve("specialtysmp.json");
    }

    public static State load(MinecraftServer server) {
        Path f = file(server);
        if (!Files.exists(f)) return new State();
        try {
            var type = new com.google.gson.reflect.TypeToken<State>() {}.getType();
            State s = GSON.fromJson(Files.readString(f), type);
            return s == null ? new State() : s;
        } catch (IOException e) {
            throw new IllegalStateException("Could not read " + f, e);
        }
    }

    public void save(MinecraftServer server) {
        try {
            Files.writeString(file(server), GSON.toJson(this));
        } catch (IOException e) {
            SpecialtyMod.LOG.error("Could not save Specialty SMP data", e);
        }
    }

    public PlayerData get(UUID id) {
        return players.computeIfAbsent(id, k -> {
            PlayerData d = new PlayerData();
            d.starter = Style.values()[new Random().nextInt(Style.values().length)];
            d.add(d.starter, 1);
            return d;
        });
    }
}
