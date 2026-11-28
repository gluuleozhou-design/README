"""Build a runnable Minecraft 'runtime' for previewing Wraith's GUI offline.

Copies the compile-only stubs (stubgen/src + ext) and turns the handful of classes the GUI path
touches into working shims that forward to the harness (software rasterizer + AWT fonts).
"""
import os, re, shutil, glob

STUB = '/home/claude/stubgen'
RT = '/home/claude/preview/rt'
shutil.rmtree(RT, ignore_errors=True)
shutil.copytree(STUB + '/src', RT)
shutil.copytree(STUB + '/ext', RT, dirs_exist_ok=True)


def path(rel):
    return os.path.join(RT, rel.replace('.', '/') + '.java')


def edit(cls, *pairs, add=None, regex=()):
    p = path(cls)
    s = open(p).read()
    for old, new in pairs:
        if old not in s:
            raise SystemExit(f'{cls}: missing {old!r}')
        s = s.replace(old, new, 1)
    for pat, rep in regex:
        s, k = re.subn(pat, rep, s)
        if not k:
            raise SystemExit(f'{cls}: regex matched nothing {pat!r}')
    if add:
        i = s.rindex('}')
        s = s[:i] + add + '\n}\n'
    open(p, 'w').write(s)


# ------------------------------------------------------------------ text
edit('net.minecraft.text.Text',
     ('public static net.minecraft.text.Style getStyle() { return null; }', 'public net.minecraft.text.Style getStyle() { return h$style; }'),
     ('public static java.lang.String getLiteralString() { return null; }', 'public java.lang.String getLiteralString() { return h$s; }'),
     ('public static net.minecraft.text.MutableText literal(java.lang.String a0) { return null; }', 'public static net.minecraft.text.MutableText literal(java.lang.String a0) { return new net.minecraft.text.MutableText(a0); }'),
     ('public static net.minecraft.text.Text of(java.lang.String a0) { return null; }', 'public static net.minecraft.text.Text of(java.lang.String a0) { return literal(a0); }'),
     ('public static net.minecraft.text.MutableText translatable(java.lang.String a0) { return null; }', 'public static net.minecraft.text.MutableText translatable(java.lang.String a0) { return literal(a0); }'),
     ('public static net.minecraft.text.MutableText empty() { return null; }', 'public static net.minecraft.text.MutableText empty() { return literal(""); }'),
     add='    public java.lang.String h$s = ""; public net.minecraft.text.Style h$style;\n    public java.lang.String getString() { return h$s; }')

mt = path('net.minecraft.text.MutableText')
s = open(mt).read()
s = s.replace('public class MutableText {', 'public class MutableText extends net.minecraft.text.Text {')
s = s.replace('public static net.minecraft.text.MutableText setStyle(net.minecraft.text.Style a0) { return null; }',
              'public net.minecraft.text.MutableText setStyle(net.minecraft.text.Style a0) { this.h$style = a0; return this; }')
s = s.replace('public static net.minecraft.text.MutableText append(net.minecraft.text.Text a0) { return null; }',
              'public net.minecraft.text.MutableText append(net.minecraft.text.Text a0) { if (a0 != null) h$s += a0.getString(); return this; }')
s = s.replace('public static net.minecraft.text.MutableText append(java.lang.String a0) { return null; }',
              'public net.minecraft.text.MutableText append(java.lang.String a0) { h$s += a0; return this; }')
s = re.sub(r'public static net\.minecraft\.text\.MutableText (formatted|styled|fillStyle|withColor)\(([^)]*)\) \{ return null; \}',
           r'public net.minecraft.text.MutableText \1(\2) { return this; }', s)
s = s.replace('    public MutableText() {}', '    public MutableText() {}\n    public MutableText(java.lang.String s) { this.h$s = s; }')
open(mt, 'w').write(s)

st = path('net.minecraft.text.Style')
s = open(st).read()
s = s.replace('public static net.minecraft.text.Style EMPTY;', 'public static net.minecraft.text.Style EMPTY = new net.minecraft.text.Style();')
s = s.replace('public static net.minecraft.text.Style withFont(net.minecraft.util.Identifier a0) { return null; }',
              'public net.minecraft.text.Style withFont(net.minecraft.util.Identifier a0) { net.minecraft.text.Style s = new net.minecraft.text.Style(); s.h$font = a0; return s; }')
s = re.sub(r'public static net\.minecraft\.text\.Style (with\w+)\(([^)]*)\) \{ return null; \}',
           r'public net.minecraft.text.Style \1(\2) { net.minecraft.text.Style s = new net.minecraft.text.Style(); s.h$font = this.h$font; return s; }', s)
s = s.replace('public static net.minecraft.util.Identifier getFont() { return null; }', 'public net.minecraft.util.Identifier getFont() { return h$font; }')
i = s.rindex('}')
s = s[:i] + '    public net.minecraft.util.Identifier h$font;\n}\n'
open(st, 'w').write(s)

idf = path('net.minecraft.util.Identifier')
s = open(idf).read()
s = s.replace('public Identifier(java.lang.String a0, java.lang.String a1) {}', 'public Identifier(java.lang.String a0, java.lang.String a1) { h$ns = a0; h$path = a1; }')
s = s.replace('public static java.lang.String getPath() { return null; }', 'public java.lang.String getPath() { return h$path; }')
s = s.replace('public static java.lang.String getNamespace() { return null; }', 'public java.lang.String getNamespace() { return h$ns; }')
s = s.replace('public static net.minecraft.util.Identifier of(java.lang.String a0, java.lang.String a1) { return null; }',
              'public static net.minecraft.util.Identifier of(java.lang.String a0, java.lang.String a1) { return new net.minecraft.util.Identifier(a0, a1); }')
s = s.replace('public static net.minecraft.util.Identifier of(java.lang.String a0) { return null; }',
              'public static net.minecraft.util.Identifier of(java.lang.String a0) { int i = a0.indexOf(\':\'); return i < 0 ? new net.minecraft.util.Identifier("minecraft", a0) : new net.minecraft.util.Identifier(a0.substring(0, i), a0.substring(i + 1)); }')
s = re.sub(r'\n    public static (boolean equals|int hashCode|java\.lang\.String toString)\([^)]*\) \{[^}]*\}', '', s)
i = s.rindex('}')
s = s[:i] + '''    public java.lang.String h$ns = "minecraft", h$path = "";
    @Override public boolean equals(java.lang.Object o) { return o instanceof net.minecraft.util.Identifier i && i.h$ns.equals(h$ns) && i.h$path.equals(h$path); }
    @Override public int hashCode() { return h$ns.hashCode() * 31 + h$path.hashCode(); }
    @Override public java.lang.String toString() { return h$ns + ":" + h$path; }
}
'''
open(idf, 'w').write(s)

# ------------------------------------------------------------------ screens: instance methods so Wraith's screens can override
INSTANCE = ['init', 'render', 'renderBackground', 'tick', 'close', 'removed', 'shouldPause', 'shouldCloseOnEsc',
            'mouseClicked', 'mouseReleased', 'mouseDragged', 'mouseScrolled', 'keyPressed', 'keyReleased', 'charTyped',
            'getTitle', 'resize', 'mouseMoved', 'isMouseOver', 'applyBlur', 'filesDragged', 'onDisplayed', 'blur',
            'renderInGameBackground', 'renderDarkening', 'renderPanoramaBackground', 'clearChildren', 'clearAndInit', 'getFocused', 'setFocused']
ext_re = re.compile(r'public (?:abstract )?class (\w+)(?:<[^>]*>)? extends ([\w.]+)')
parents = {}
for f in glob.glob(RT + '/net/minecraft/**/*.java', recursive=True):
    head = open(f).read(4000)
    m = ext_re.search(head)
    if m:
        pkg = os.path.relpath(f, RT)[:-5].replace('/', '.')
        parents[pkg] = (m.group(2), f)
screens = {'net.minecraft.client.gui.screen.Screen'}
changed = True
while changed:
    changed = False
    for c, (p, f) in parents.items():
        if c not in screens and p in screens:
            screens.add(c)
            changed = True
mre = re.compile(r'public static ([\w.\[\]<>]+) (' + '|'.join(INSTANCE) + r')\(')
for c in screens:
    f = path(c)
    s = open(f).read()
    s = mre.sub(r'public \1 \2(', s)
    if c == 'net.minecraft.client.gui.screen.Screen':
        s = s.replace('public class Screen extends net.minecraft.client.gui.AbstractParentElement', 'public class Screen')
        for fld in ('client', 'width', 'height', 'textRenderer'):
            s = re.sub(r'public static ([\w.]+) ' + fld + ';', r'public \1 ' + fld + ';', s)
        s = s.replace('public Screen(net.minecraft.text.Text a0) {}', 'public Screen(net.minecraft.text.Text a0) { this.h$title = a0; }')
        s = re.sub(r'public void init\(net\.minecraft\.client\.MinecraftClient a0, int a1, int a2\) \{\s*\}',
                   'public void init(net.minecraft.client.MinecraftClient a0, int a1, int a2) { this.client = a0; this.width = a1; this.height = a2; this.textRenderer = net.minecraft.client.MinecraftClient.textRenderer; init(); }', s)
        s = s.replace('public void init() {  }', 'protected void init() {  }')
        s = re.sub(r'public net\.minecraft\.text\.Text getTitle\(\) \{ return null; \}', 'public net.minecraft.text.Text getTitle() { return h$title; }', s)
        i = s.rindex('}')
        s = s[:i] + '    public net.minecraft.text.Text h$title;\n}\n'
    open(f, 'w').write(s)
print('screen classes made overridable:', len(screens))

# ------------------------------------------------------------------ drawing
edit('net.minecraft.client.gui.DrawContext',
     ('public static net.minecraft.client.util.math.MatrixStack getMatrices() { return null; }', 'public static net.minecraft.client.util.math.MatrixStack getMatrices() { return harness.H.MATRICES; }'),
     ('public static void draw(java.util.function.Consumer a0) {  }', 'public static void draw(java.util.function.Consumer<net.minecraft.client.render.VertexConsumerProvider> a0) { a0.accept(new net.minecraft.client.render.VertexConsumerProvider()); }'),
     ('public static void enableScissor(int a0, int a1, int a2, int a3) {  }', 'public static void enableScissor(int a0, int a1, int a2, int a3) { harness.Raster.pushScissor(a0, a1, a2, a3); }'),
     ('public static void disableScissor() {  }', 'public static void disableScissor() { harness.Raster.popScissor(); }'),
     ('public static int drawText(net.minecraft.client.font.TextRenderer a0, net.minecraft.text.Text a1, int a2, int a3, int a4, boolean a5) { return 0; }',
      'public static int drawText(net.minecraft.client.font.TextRenderer a0, net.minecraft.text.Text a1, int a2, int a3, int a4, boolean a5) { return harness.Raster.text(a1, a2, a3, a4); }'),
     ('public static int drawText(net.minecraft.client.font.TextRenderer a0, java.lang.String a1, int a2, int a3, int a4, boolean a5) { return 0; }',
      'public static int drawText(net.minecraft.client.font.TextRenderer a0, java.lang.String a1, int a2, int a3, int a4, boolean a5) { return harness.Raster.text(net.minecraft.text.Text.literal(a1), a2, a3, a4); }'))

ms = path('net.minecraft.client.util.math.MatrixStack')
s = open(ms).read()
rep = {
    'public static void push() {  }': 'public static void push() { harness.H.push(); }',
    'public static void pop() {  }': 'public static void pop() { harness.H.pop(); }',
    'public static void translate(double a0, double a1, double a2) {  }': 'public static void translate(double a0, double a1, double a2) { harness.H.top().translate((float) a0, (float) a1, (float) a2); }',
    'public static void translate(float a0, float a1, float a2) {  }': 'public static void translate(float a0, float a1, float a2) { harness.H.top().translate(a0, a1, a2); }',
    'public static void scale(float a0, float a1, float a2) {  }': 'public static void scale(float a0, float a1, float a2) { harness.H.top().scale(a0, a1, a2); }',
    'public static void multiply(java.lang.Object a0) {  }': 'public static void multiply(java.lang.Object a0) { harness.H.top().rotate((org.joml.Quaternionf) a0); }',
    'public static void multiplyPositionMatrix(java.lang.Object a0) {  }': 'public static void multiplyPositionMatrix(java.lang.Object a0) { harness.H.top().mul((org.joml.Matrix4f) a0); }',
    'public static void loadIdentity() {  }': 'public static void loadIdentity() { harness.H.top().identity(); }',
    'public static net.minecraft.client.util.math.MatrixStack.Entry peek() { return null; }': 'public static net.minecraft.client.util.math.MatrixStack.Entry peek() { return new net.minecraft.client.util.math.MatrixStack.Entry(); }',
    'public static java.lang.Object getPositionMatrix() { return null; }': 'public static org.joml.Matrix4f getPositionMatrix() { return harness.H.top(); }',
}
for a, b in rep.items():
    assert a in s, a
    s = s.replace(a, b)
open(ms, 'w').write(s)

vc = path('net.minecraft.client.render.VertexConsumer')
s = open(vc).read()
s = s.replace('public static net.minecraft.client.render.VertexConsumer vertex(java.lang.Object a0, float a1, float a2, float a3) { return null; }',
              'public static net.minecraft.client.render.VertexConsumer vertex(java.lang.Object a0, float a1, float a2, float a3) { harness.Raster.vertex(a0, a1, a2, a3); return H$V; }')
s = s.replace('public static net.minecraft.client.render.VertexConsumer vertex(float a0, float a1, float a2) { return null; }',
              'public static net.minecraft.client.render.VertexConsumer vertex(float a0, float a1, float a2) { harness.Raster.vertex(null, a0, a1, a2); return H$V; }')
s = s.replace('public static net.minecraft.client.render.VertexConsumer color(int a0) { return null; }',
              'public static net.minecraft.client.render.VertexConsumer color(int a0) { harness.Raster.color(a0); return H$V; }')
s = s.replace('public static net.minecraft.client.render.VertexConsumer color(int a0, int a1, int a2, int a3) { return null; }',
              'public static net.minecraft.client.render.VertexConsumer color(int a0, int a1, int a2, int a3) { harness.Raster.color((a3 << 24) | (a0 << 16) | (a1 << 8) | a2); return H$V; }')
s = s.replace('public static net.minecraft.client.render.VertexConsumer color(float a0, float a1, float a2, float a3) { return null; }',
              'public static net.minecraft.client.render.VertexConsumer color(float a0, float a1, float a2, float a3) { return color((int) (a0 * 255), (int) (a1 * 255), (int) (a2 * 255), (int) (a3 * 255)); }')
i = s.rindex('}')
s = s[:i] + '    public static net.minecraft.client.render.VertexConsumer H$V = new net.minecraft.client.render.VertexConsumer();\n}\n'
open(vc, 'w').write(s)

edit('net.minecraft.client.render.VertexConsumerProvider',
     ('public static net.minecraft.client.render.VertexConsumer getBuffer(net.minecraft.client.render.RenderLayer a0) { return null; }',
      'public static net.minecraft.client.render.VertexConsumer getBuffer(net.minecraft.client.render.RenderLayer a0) { return net.minecraft.client.render.VertexConsumer.H$V; }'))

# ------------------------------------------------------------------ client + window
edit('net.minecraft.client.MinecraftClient',
     ('public static net.minecraft.client.MinecraftClient getInstance() { return null; }', 'public static net.minecraft.client.MinecraftClient getInstance() { return harness.H.client; }'),
     ('public static net.minecraft.client.util.Window getWindow() { return null; }', 'public static net.minecraft.client.util.Window getWindow() { return harness.H.window; }'),
     ('public static void setScreen(net.minecraft.client.gui.screen.Screen a0) {  }', 'public static void setScreen(net.minecraft.client.gui.screen.Screen a0) { harness.H.screen = a0; }'))
win = path('net.minecraft.client.util.Window')
s = open(win).read()
for name, val in [('getScaleFactor', 'harness.H.scale'), ('getScaledWidth', 'harness.H.sw'), ('getScaledHeight', 'harness.H.sh'),
                  ('getFramebufferWidth', 'harness.H.fw'), ('getFramebufferHeight', 'harness.H.fh'), ('getWidth', 'harness.H.fw'), ('getHeight', 'harness.H.fh')]:
    s, k = re.subn(r'public static (double|int) ' + name + r'\(\) \{ return 0; \}', r'public static \1 ' + name + '() { return (\\1) ' + val + '; }', s)
    assert k == 1, name
open(win, 'w').write(s)

# ------------------------------------------------------------------ fonts
edit('net.minecraft.client.font.TextRenderer',
     ('public class TextRenderer {', 'public class TextRenderer implements dev.wraith.mixin.TextRendererInvoker {'),
     ('public static net.minecraft.client.font.TextHandler getTextHandler() { return null; }', 'public static net.minecraft.client.font.TextHandler getTextHandler() { return harness.Fonts.HANDLER; }'),
     ('public static int getWidth(java.lang.String a0) { return 0; }', 'public static int getWidth(java.lang.String a0) { return Math.round(harness.Fonts.width(net.minecraft.text.Text.literal(a0))); }'),
     add='    public net.minecraft.client.font.FontStorage wraith$getFontStorage(net.minecraft.util.Identifier id) { return harness.Fonts.storage(id); }')
edit('net.minecraft.client.font.TextHandler',
     add='    public float getWidth(net.minecraft.text.Text t) { return harness.Fonts.width(t); }')
edit('net.minecraft.client.font.FontStorage',
     ('public class FontStorage {', 'public class FontStorage implements dev.wraith.mixin.FontStorageInvoker {'),
     add='    public net.minecraft.util.Identifier h$id; public net.minecraft.client.font.BakedGlyph h$H;\n'
         '    public net.minecraft.client.font.BakedGlyph wraith$getBaked(int c) { return h$H; }\n'
         '    public net.minecraft.util.Identifier wraith$getId() { return h$id; }')
edit('net.minecraft.client.font.BakedGlyph',
     ('public class BakedGlyph {', 'public class BakedGlyph implements dev.wraith.mixin.BakedGlyphAccessor {'),
     add='    public float h$minY, h$maxY;\n'
         '    public float wraith$getMinY() { return h$minY; }\n'
         '    public float wraith$getMaxY() { return h$maxY; }')

# ------------------------------------------------------------------ JOML: real maths
for f in ('Matrix4f', 'Vector3f', 'Quaternionf'):
    shutil.copy(f'/home/claude/preview/joml/{f}.java', RT + f'/org/joml/{f}.java')
print('runtime ready')

edit('net.minecraft.util.math.RotationAxis',
     ('public static java.lang.Object rotationDegrees(float a0) { return null; }',
      'public static java.lang.Object rotationDegrees(float a0) { return new org.joml.Quaternionf().rotateZ((float) Math.toRadians(a0)); }'))

open(RT + '/org/slf4j/LoggerFactory.java', 'w').write('''package org.slf4j;
public class LoggerFactory {
    static final Logger L = new Logger() {
        void p(String lvl, String s, Object... a) { if (System.getenv("PV_LOG") == null && !lvl.equals("ERROR") && !lvl.equals("WARN")) return; for (Object o : a) s = s.replaceFirst("\\\\{\\\\}", java.util.regex.Matcher.quoteReplacement(String.valueOf(o))); System.err.println("[" + lvl + "] " + s); if (a.length > 0 && a[a.length - 1] instanceof Throwable t) t.printStackTrace(); }
        public void info(String s, Object... a) { p("INFO", s, a); }
        public void warn(String s, Object... a) { p("WARN", s, a); }
        public void error(String s, Object... a) { p("ERROR", s, a); }
        public void debug(String s, Object... a) { }
        public void error(String s, Throwable t) { p("ERROR", s); t.printStackTrace(); }
        public void warn(String s, Throwable t) { p("WARN", s); t.printStackTrace(); }
    };
    public static Logger getLogger(String n) { return L; }
    public static Logger getLogger(Class<?> c) { return L; }
}
''')

open(RT + '/net/fabricmc/loader/api/FabricLoader.java', 'w').write('''package net.fabricmc.loader.api;
public interface FabricLoader {
    FabricLoader H = new FabricLoader() {
        java.nio.file.Path game() { java.nio.file.Path p = java.nio.file.Path.of(System.getProperty("pv.game", "/tmp/pv-game")); try { java.nio.file.Files.createDirectories(p.resolve("config")); } catch (Exception e) {} return p; }
        public java.nio.file.Path getGameDir() { return game(); }
        public java.nio.file.Path getConfigDir() { return game().resolve("config"); }
        public boolean isModLoaded(String id) { return false; }
        public java.util.Optional<ModContainer> getModContainer(String id) { return java.util.Optional.empty(); }
    };
    static FabricLoader getInstance() { return H; }
    java.nio.file.Path getGameDir(); java.nio.file.Path getConfigDir(); boolean isModLoaded(String id); java.util.Optional<ModContainer> getModContainer(String id);
}
''')
