package dev.stagecraft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stagecraft.mod.ActorEggItem;
import dev.stagecraft.net.StatePayload;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.ColorProviderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Screens only show state and send ordinary commands; the server stays in charge of everything. */
public final class StageClient implements ClientModInitializer {
    static JsonObject state = new JsonObject();
    static JsonObject hud = new JsonObject();

    static void command(String command) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.connection.sendCommand(command);
    }
    /** Run a command, then ask for fresh data. */
    static void act(String command) {
        command(command);
        command("stage sync");
    }
    static boolean recording() { return hud.has("recording") && !hud.get("recording").getAsString().isEmpty(); }

    @Override
    public void onInitializeClient() {
        if (Boolean.getBoolean("stagecraft.smoke")) Smoke.install();
        SkinClient.register();
        ColorProviderRegistry.ITEM.register((stack, layer) -> layer == 0 ? 0xFF2F6FB5 : 0xFFF2C14E, ActorEggItem.EGG);

        KeyMapping director = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.stagecraft.director",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.stagecraft"));
        KeyMapping timeline = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.stagecraft.timeline",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, "category.stagecraft"));
        // unbound by default: an optional second way to stop, besides sneak + swap-hands
        KeyMapping stop = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.stagecraft.stop",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.stagecraft"));

        KeyMapping emotes = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.stagecraft.emotes",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, "category.stagecraft"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (director.consumeClick()) command("stage sync director");
            while (timeline.consumeClick()) command("stage sync timeline");
            while (emotes.consumeClick()) if (client.screen == null) client.setScreen(new EmoteScreen());
            while (stop.consumeClick()) if (recording()) command("stage record stop");
        });

        ClientPlayNetworking.registerGlobalReceiver(StatePayload.TYPE, (payload, context) -> {
            JsonObject o = JsonParser.parseString(payload.json()).getAsJsonObject();
            context.client().execute(() -> receive(o));
        });

        HudRenderCallback.EVENT.register((g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.options.hideGui || mc.screen != null) return;
            List<String> lines = new ArrayList<>();
            List<Integer> colors = new ArrayList<>();
            if (recording()) {
                lines.add("REC  " + hud.get("recording").getAsString() + "  " + hud.get("tick").getAsInt() / 20 + "s"); colors.add(0xFFFF5555);
                lines.add("Sneak + swap-hands, or Esc > Stop recording"); colors.add(0xFFB8BFCC);
            } else if (hud.has("playing") && hud.get("playing").getAsBoolean()) {
                lines.add((hud.get("paused").getAsBoolean() ? "Paused  " : "Playing  ") + hud.get("tick").getAsInt() / 20 + "s"); colors.add(0xFF77FF77);
            }
            if (hud.has("controlling") && !hud.get("controlling").getAsString().isEmpty()) {
                lines.add("Acting as " + hud.get("controlling").getAsString()); colors.add(0xFF77CCFF);
            }
            if (lines.isEmpty()) return;
            int w = 0;
            for (String l : lines) w = Math.max(w, mc.font.width(l));
            g.fill(4, 4, 16 + w + 4, 8 + lines.size() * 11, 0x99101418);
            if (recording()) g.fill(7, 7, 11, 11, 0xFFFF5555);
            for (int i = 0; i < lines.size(); i++) g.drawString(mc.font, lines.get(i), 14, 7 + i * 11, colors.get(i));
        });

        // the on-screen stop button
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof PauseScreen && recording())
                Screens.getButtons(screen).add(Button.builder(Component.literal("■ Stop recording"), b -> {
                    command("stage record stop");
                    client.setScreen(null);
                }).bounds(width / 2 - 75, 8, 150, 20).build());
        });
    }

    static void receive(JsonObject o) {
        if (o.get("kind").getAsString().equals("hud")) { hud = o; return; }
        state = o;
        Minecraft mc = Minecraft.getInstance();
        String open = o.get("open").getAsString();
        if (open.equals("director")) mc.setScreen(new DirectorScreen());
        else if (open.equals("timeline")) mc.setScreen(new TimelineScreen());
        else if (open.startsWith("character:")) mc.setScreen(new CharacterScreen(open.substring(10)));
        else if (mc.screen instanceof StageScreen s) s.refresh();
    }
}
