package harness;

import java.io.File;

/** Top row: the original filled lotus; bottom row: the edge-lit one (args: out.png [theme]). */
public final class GlowShots {
    public static void main(String[] a) throws Exception {
        H.size(1600, 900, 1);
        net.minecraft.client.MinecraftClient.textRenderer = new net.minecraft.client.font.TextRenderer();
        String name = a.length > 1 ? a[1] : "Void";
        dev.wraith.theme.Theme theme = null;
        for (dev.wraith.theme.Theme t : dev.wraith.theme.Themes.builtIn()) if (t.name.equalsIgnoreCase(name)) theme = t;
        Raster.capture = true;
        Raster.begin(1600, 900, 0xFF07060A);
        dev.wraith.render.Render2D.begin(1f);
        net.minecraft.client.gui.DrawContext ctx = new net.minecraft.client.gui.DrawContext();
        dev.wraith.model.Model[] ms = dev.wraith.model.Model.values();
        for (int i = 0; i < ms.length; i++) {
            float cx = 200 + i * 400;
            int c = dev.wraith.model.ModelLook.shade(theme.accent | 0xFF000000, ms[i]);
            int g = dev.wraith.model.ModelLook.shade(theme.glow | 0xFF000000, ms[i]);
            dev.wraith.render.GlowRenderer.dot(ctx, cx, 230, 110, 140, dev.wraith.util.ColorUtil.withAlpha(g, 0.16f));
            dev.wraith.render.LotusRenderer.model(ctx, ms[i], cx, 330, 150, c, 0f);
            dev.wraith.render.LotusGlow.still(ctx, ms[i], cx, 760, 150, dev.wraith.render.LotusGlow.Ink.of(c, g), 0f, 0f);
            dev.wraith.font.FontRenderer.drawCentered(ctx, ms[i].title.toUpperCase(), cx, 850, 0xFFF0EAF8, dev.wraith.font.FontStyle.HEADER);
        }
        javax.imageio.ImageIO.write(Raster.img, "png", new File(a[0]));
    }
}
