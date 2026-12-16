package dev.stagecraft.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Self-test for the screens, run only with -Dstagecraft.smoke=true (the build server does this).
 * It makes a world, opens every screen, presses buttons and fails on a rejected command.
 */
final class Smoke {
    private Smoke() {}
    private static final Logger LOG = LoggerFactory.getLogger("smoke");
    private record Step(int delay, Runnable action) {}
    private static final ArrayDeque<Step> steps = new ArrayDeque<>();
    private static final List<String> failures = new ArrayList<>();
    private static int ticks, waited, total;
    private static boolean created, scripted;
    private static int shots;

    static void install() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            String text = message.getString();
            LOG.info("chat: {}", text);
            if (text.startsWith("Unknown") || text.startsWith("Choose one of") || text.startsWith("Missing argument")
                    || text.startsWith("Not a number") || text.contains("Incorrect argument")) failures.add(text);
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            try { tick(mc); }
            catch (Throwable t) { LOG.error("SMOKE FAIL", t); Runtime.getRuntime().halt(1); }
        });
    }

    private static void tick(Minecraft mc) {
        if (++total > 20 * 240) throw new IllegalStateException("timed out on " + mc.screen);
        if (!created) {
            if (mc.getOverlay() == null && mc.screen != null && ++ticks > 60) {
                created = true;
                mc.options.onboardAccessibility = false;
                mc.options.pauseOnLostFocus = false;
                mc.createWorldOpenFlows().createFreshLevel("smoke",
                    new LevelSettings("smoke", GameType.CREATIVE, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                    new WorldOptions(1L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                    new TitleScreen());
            }
            return;
        }
        if (mc.player == null || mc.level == null) return;
        if (!scripted) { scripted = true; script(mc); }
        Step next = steps.peek();
        if (next == null || ++waited < next.delay) return;
        waited = 0;
        steps.poll();
        next.action.run();
    }

    private static void then(int wait, Runnable action) { steps.add(new Step(wait, action)); }
    private static void send(int wait, String command) { then(wait, () -> StageClient.command(command)); }

    private static void expect(Class<? extends Screen> type) {
        then(30, () -> {
            Screen s = Minecraft.getInstance().screen;
            if (!type.isInstance(s)) throw new IllegalStateException("expected " + type.getSimpleName() + " but got " + s);
            LOG.info("opened {} with {} widgets", type.getSimpleName(), s.children().size());
            checkLayout(s);
            Screenshot.grab(Minecraft.getInstance().gameDirectory, type.getSimpleName() + "_" + (++shots) + ".png",
                Minecraft.getInstance().getMainRenderTarget(), c -> {});
        });
    }
    private static void checkLayout(Screen s) {
        List<AbstractWidget> all = new ArrayList<>();
        s.children().forEach(c -> { if (c instanceof AbstractWidget w) all.add(w); });
        for (AbstractWidget w : all)
            if (w.getX() < 0 || w.getY() < 0 || w.getX() + w.getWidth() > s.width || w.getY() + w.getHeight() > s.height)
                LOG.warn("LAYOUT off screen on {}: '{}'", s.getClass().getSimpleName(), w.getMessage().getString());
        for (int i = 0; i < all.size(); i++) for (int j = i + 1; j < all.size(); j++) {
            AbstractWidget a = all.get(i), b = all.get(j);
            if (a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                    && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight())
                LOG.warn("LAYOUT overlap on {}: '{}' and '{}'", s.getClass().getSimpleName(), a.getMessage().getString(), b.getMessage().getString());
        }
    }
    /** Presses every matching button, one per step, finding it again by label after each rebuild. */
    private static void pressAll(Predicate<String> wanted) {
        then(2, () -> {
            Screen s = Minecraft.getInstance().screen;
            List<Integer> found = new ArrayList<>();
            for (int i = 0; i < s.children().size(); i++)
                if (s.children().get(i) instanceof Button b && wanted.test(b.getMessage().getString())) found.add(i);
            LOG.info("pressing {} buttons on {}", found.size(), s.getClass().getSimpleName());
            ArrayDeque<Step> rest = new ArrayDeque<>(steps);
            steps.clear();
            for (int index : found) then(6, () -> {
                Screen now = Minecraft.getInstance().screen;
                if (now != null && index < now.children().size() && now.children().get(index) instanceof Button b) b.onPress();
            });
            steps.addAll(rest);
        });
    }
    /** Not navigation, playback control, or something that leaves the screen. */
    private static boolean safe(String l) {
        for (String n : StageScreen.NAV) if (l.equals(n)) return false;
        return !(l.equals("Start") || l.equals("Pause") || l.equals("Resume") || l.equals("Stop") || l.equals("Reset") || l.startsWith("<")
            || l.startsWith("Delete") || l.equals("Remove character") || l.startsWith("Click again") || l.equals("Preview"));
    }
    private static void press(String label) {
        then(5, () -> {
            for (var c : new ArrayList<>(Minecraft.getInstance().screen.children()))
                if (c instanceof Button b && b.getMessage().getString().equals(label)) { b.onPress(); return; }
            throw new IllegalStateException("no button " + label + " on " + Minecraft.getInstance().screen);
        });
    }

    private static void script(Minecraft mc) {
        send(60, "stage spawn Smoke 3");
        send(10, "stage set all faction red");
        send(5, "stage set Smoke1 mode ACTOR");
        send(5, "give @s stagecraft:actor_egg");
        send(5, "stage camera key shot1 0");
        send(5, "stage script s at 1 : stage say Smoke1 hello");

        // record, then use the on-screen stop button in the pause menu
        send(5, "stage record start Smoke1");
        then(40, () -> mc.setScreen(new PauseScreen(true)));
        then(20, () -> {
            boolean has = Screens.getButtons(mc.screen).stream().anyMatch(w -> w.getMessage().getString().contains("Stop recording"));
            if (!has) throw new IllegalStateException("no on-screen stop button while recording");
        });
        send(2, "stage record stop");
        then(2, () -> mc.setScreen(null));

        send(30, "stage sync director");
        expect(DirectorScreen.class);
        press("Get egg");
        for (String page : new String[]{"Groups", "Scene", "Cameras", "Settings"}) {
            press(page);
            expect(DirectorScreen.class);
            pressAll(l -> safe(l) && !l.startsWith("Play") && !l.startsWith("Load") && !l.equals("Free camera") && !l.startsWith("⚑") && !l.startsWith("◆"));
        }
        press("Cast");
        expect(DirectorScreen.class);

        send(10, "stage sync character:Smoke2");
        expect(CharacterScreen.class);
        for (String tab : new String[]{"Combat", "Tags", "Status", "Actions", "Identity"}) {
            press(tab);
            expect(CharacterScreen.class);
            pressAll(l -> l.contains(":") || l.equals("Stop REC") || l.equals("Save clip") || l.equals("Duplicate"));
        }

        then(10, () -> mc.setScreen(new ScriptScreen("Smoke1", "s")));
        expect(ScriptScreen.class);
        pressAll(l -> l.equals("Assign") || l.contains(":") || l.equals("Add step"));

        then(10, () -> mc.setScreen(new EmoteScreen()));
        expect(EmoteScreen.class);
        send(5, "stage sync");
        then(10, () -> mc.setScreen(new GroupScreen("red")));
        expect(GroupScreen.class);
        for (String tab : new String[]{"Formation", "Orders", "Rules"}) {
            press(tab);
            expect(GroupScreen.class);
            pressAll(l -> safe(l) && !l.equals("Rules") && !l.equals("Formation") && !l.equals("Orders") && !l.equals("OK"));
        }

        then(10, () -> mc.setScreen(null));
        send(5, "stage sync timeline");
        expect(TimelineScreen.class);
        then(5, () -> {
            var s = (TimelineScreen) mc.screen;
            s.mouseClicked(100, s.top + 6, 0); s.mouseReleased(100, s.top + 6, 0); // select the first clip
            s.mouseClicked(160, s.top - 5, 0); s.mouseReleased(160, s.top - 5, 0); // scrub on the ruler
        });
        for (String tab : new String[]{"Clip", "Keys", "Library", "Transport"}) {
            press(tab);
            expect(TimelineScreen.class);
            pressAll(l -> safe(l) && !l.equals("Clip") && !l.equals("Keys") && !l.equals("Library") && !l.equals("Transport") && !l.equals("Delete") && !l.equals("Del key"));
        }

        // a PNG skin from this computer: upload, wear, and see it taken up by the client
        then(10, () -> {
            try {
                var image = new com.mojang.blaze3d.platform.NativeImage(64, 64, true);
                for (int x = 0; x < 64; x++) for (int y = 0; y < 64; y++) image.setPixelRGBA(x, y, 0xFF2030F0 ^ (x * 4 << 8));
                var dir = SkinClient.folder();
                java.nio.file.Files.createDirectories(dir);
                image.writeToFile(dir.resolve("My Test Skin.png"));
                image.close();
                var small = new com.mojang.blaze3d.platform.NativeImage(32, 32, true);
                small.writeToFile(dir.resolve("small.png"));
                small.close();
            } catch (java.io.IOException e) { throw new IllegalStateException(e); }
            if (SkinClient.upload(SkinClient.folder().resolve("small.png")) != null) throw new IllegalStateException("a 32x32 skin was accepted");
            String name = SkinClient.upload(SkinClient.folder().resolve("My Test Skin.png"));
            if (!"My_Test_Skin".equals(name)) throw new IllegalStateException("skin name was " + name);
        });
        send(10, "stage spawn Skinned");
        send(40, "stage set Skinned skin file:My_Test_Skin");
        then(40, () -> {
            var info = mc.getConnection().getOnlinePlayers().stream().filter(p -> p.getProfile().getName().equals("Skinned")).findFirst()
                .orElseThrow(() -> new IllegalStateException("Skinned missing from the tab list: " + mc.getConnection().getOnlinePlayers().stream().map(q -> q.getProfile().getName()).toList()));
            if (!SkinClient.wears(info.getProfile().getId())) throw new IllegalStateException("the PNG skin was not applied on the client");
            if (!info.getSkin().texture().getPath().startsWith("skins/my_test_skin")) throw new IllegalStateException("PlayerInfo did not use it: " + info.getSkin().texture());
            LOG.info("PNG skin applied: {}", info.getSkin().texture());
        });
        then(5, () -> mc.setScreen(new SkinScreen("Skinned")));
        expect(SkinScreen.class);

        // the world itself, with characters drawn and in the tab list
        then(20, () -> {
            mc.setScreen(null);
            if (mc.getConnection().getOnlinePlayers().size() < 2) throw new IllegalStateException("characters missing from the tab list");
            LOG.info("tab list: {}", mc.getConnection().getOnlinePlayers().stream().map(p -> p.getProfile().getName()).toList());
        });
        then(60, () -> {
            Screenshot.grab(mc.gameDirectory, "world.png", mc.getMainRenderTarget(), c -> {});
            if (!failures.isEmpty()) throw new IllegalStateException("rejected commands: " + failures);
            LOG.info("SMOKE PASS");
        });
        then(40, mc::stop);
    }
}
