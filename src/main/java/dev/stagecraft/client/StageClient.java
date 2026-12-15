package dev.stagecraft.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import dev.stagecraft.mod.ActorEggItem;
import dev.stagecraft.net.StatePayload;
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
            int y = 6;
            if (recording()) {
                g.drawString(mc.font, "● REC " + hud.get("recording").getAsString() + "  " + hud.get("tick").getAsInt() / 20 + "s", 6, y, 0xFFFF5555);
                y += 11;
                g.drawString(mc.font, "Sneak + swap-hands, or Esc > Stop recording", 6, y, 0xFFCCCCCC);
                y += 11;
            } else if (hud.has("playing") && hud.get("playing").getAsBoolean()) {
                g.drawString(mc.font, (hud.get("paused").getAsBoolean() ? "|| " : "▶ ") + hud.get("tick").getAsInt() / 20 + "s", 6, y, 0xFF77FF77);
                y += 11;
            }
            if (hud.has("controlling") && !hud.get("controlling").getAsString().isEmpty())
                g.drawString(mc.font, "Acting as " + hud.get("controlling").getAsString(), 6, y, 0xFF77CCFF);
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
