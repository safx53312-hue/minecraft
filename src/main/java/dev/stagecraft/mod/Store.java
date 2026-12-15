package dev.stagecraft.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.stagecraft.core.Model.Project;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** JSON files under <world>/stagecraft/. Writes go through a temp file so a crash cannot truncate a save. */
public final class Store {
    public static final Gson GSON = new GsonBuilder().create();
    private final Path root;
    public Store(Path root) { this.root = root; }
    public Path root() { return root; }

    public static String safe(String name) {
        if (!name.matches("[A-Za-z0-9_-]{1,48}")) throw new IllegalArgumentException("Use 1-48 letters, digits, _ or -");
        return name;
    }
    public Path file(String kind, String name) { return root.resolve(kind).resolve(safe(name) + ".json"); }
    public boolean exists(String kind, String name) { return Files.exists(file(kind, name)); }

    public void write(String kind, String name, Object value) {
        try {
            Path f = file(kind, name);
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(value), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) { throw new IllegalStateException("Could not save " + name + ": " + e.getMessage(), e); }
    }
    public <T> T read(String kind, String name, Class<T> type) {
        try {
            if (!exists(kind, name)) return null;
            return GSON.fromJson(Files.readString(file(kind, name), StandardCharsets.UTF_8), type);
        } catch (IOException e) { throw new IllegalStateException("Could not load " + name + ": " + e.getMessage(), e); }
    }
    public Project loadProject() {
        Project p = read("project", "current", Project.class);
        return p == null ? new Project() : p;
    }
    public void delete(String kind, String name) {
        try { Files.deleteIfExists(file(kind, name)); } catch (IOException e) { throw new IllegalStateException(e); }
    }
    public List<String> list(String kind) {
        try (var s = Files.list(root.resolve(kind))) {
            return s.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".json"))
                .map(n -> n.substring(0, n.length() - 5)).sorted().toList();
        } catch (IOException e) { return List.of(); }
    }
}
