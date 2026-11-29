package harness;

import dev.wraith.WraithClient;
import java.util.Map;

/** Which screen to open and any state to set first (kept apart so new screens are one line). */
public final class Setup {
    static void apply(WraithClient w, Map<String, String> args) {
        if (args.containsKey("model")) {
            dev.wraith.model.Models.refresh(); // what model.json says, then the one asked for (saved, so the screens' own refresh agrees)
            dev.wraith.model.Model m = dev.wraith.model.Model.byName(args.get("model"));
            if (dev.wraith.model.Models.current() != m) dev.wraith.model.Models.set(m);
            else { dev.wraith.model.Models.set(m == dev.wraith.model.Model.NEXUS ? dev.wraith.model.Model.SENTINEL : dev.wraith.model.Model.NEXUS); dev.wraith.model.Models.set(m); }
        }
    }

    static net.minecraft.client.gui.screen.Screen screen(String name) {
        return switch (name) {
            case "model" -> new dev.wraith.gui.ModelScreen(null);
            case "hud" -> new dev.wraith.gui.HudEditorScreen(null);
            case "title" -> new TitleScreen();
            default -> new dev.wraith.gui.ClickGui();
        };
    }

    static void fakeWorld() {
        try {
            net.minecraft.client.MinecraftClient.world = (net.minecraft.client.world.ClientWorld) Main.unsafe().allocateInstance(net.minecraft.client.world.ClientWorld.class);
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    static void beforeFrame(net.minecraft.client.gui.screen.Screen s, double now) {}
}
