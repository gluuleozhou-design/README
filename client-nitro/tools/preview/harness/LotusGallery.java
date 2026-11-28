package harness;

import java.io.File;

/** Every model's edge-lit lotus in several themes (args: out.png theme1,theme2,...). */
public final class LotusGallery {
    public static void main(String[] a) throws Exception {
        String[] names = (a.length > 1 ? a[1] : "Void,Gilded Obsidian,Blood Moon,Ice,Emerald").split(",");
        int W = 1920, ROW = 330, H0 = 120;
        int Hh = H0 + ROW * names.length + 30;
        H.size(W, Hh, 1);
        net.minecraft.client.MinecraftClient.textRenderer = new net.minecraft.client.font.TextRenderer();
        Raster.capture = true;
        Raster.begin(W, Hh, 0xFF07060A);
        dev.wraith.render.Render2D.begin(1f);
        net.minecraft.client.gui.DrawContext ctx = new net.minecraft.client.gui.DrawContext();
        dev.wraith.model.Model[] ms = dev.wraith.model.Model.values();
        for (int r = 0; r < names.length; r++) {
            dev.wraith.theme.Theme theme = null;
            for (dev.wraith.theme.Theme t : dev.wraith.theme.Themes.builtIn()) if (t.name.equalsIgnoreCase(names[r])) theme = t;
            float base = H0 + r * ROW + ROW * 0.78f;
            for (int i = 0; i < ms.length; i++) {
                float cx = 420 + i * 360;
                int c = dev.wraith.model.ModelLook.shade(theme.accent | 0xFF000000, ms[i]);
                int g = dev.wraith.model.ModelLook.shade(theme.glow | 0xFF000000, ms[i]);
                dev.wraith.render.GlowRenderer.dot(ctx, cx, base - 90, 120, 150, dev.wraith.util.ColorUtil.withAlpha(g, 0.14f));
                dev.wraith.render.LotusGlow.still(ctx, ms[i], cx, base, 128, dev.wraith.render.LotusGlow.Ink.of(c, g), 0f, 0f);
            }
        }
        javax.imageio.ImageIO.write(Raster.img, "png", new File(a[0]));
    }
}
