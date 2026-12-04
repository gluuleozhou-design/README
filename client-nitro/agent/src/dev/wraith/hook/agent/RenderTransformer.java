package dev.wraith.hook.agent;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Adds one call to {@code dev.wraith.hook.WraithHooks} to each of a fixed set of Minecraft methods.
 * Two shapes only, so the injected bytecode stays trivial and safe: a <b>head early-return</b>
 * ({@code if (WraithHooks.x(..)) return <const>;}) and a <b>tail call</b> ({@code WraithHooks.y(..);}
 * before each {@code return}). All logic is in {@code WraithHooks}; nothing here touches packets.
 * <p>
 * Class and method names below are the <b>named</b> (dev-runtime) names. A shipped game runs on
 * intermediary names instead ({@code net/minecraft/class_310}, {@code method_1523}): {@link AgentNames}
 * (generated from yarn 1.21.4) maps those back, so a site matches in either runtime, and the hook
 * calls it injects are rewritten into the running game's names.
 */
public final class RenderTransformer implements ClassFileTransformer, Opcodes {

    private static final String HOOKS = "dev/wraith/hook/WraithHooks";
    private static final String ENTITY = "Lnet/minecraft/entity/Entity;";
    private static final String BLOCKSTATE = "Lnet/minecraft/block/BlockState;";

    private final Map<String, List<Site>> sites = withProductionNames(build());

    /** The same sites again under each class's intermediary name. */
    private static Map<String, List<Site>> withProductionNames(Map<String, List<Site>> named) {
        Map<String, List<Site>> all = new HashMap<>(named);
        named.forEach((owner, list) -> {
            String inter = AgentNames.CLASSES.get(owner);
            if (inter != null) all.put(inter, list);
        });
        return all;
    }

    /** A named class name in a descriptor, rewritten to its intermediary name. */
    private static String toProduction(String desc) {
        for (Map.Entry<String, String> e : AgentNames.CLASSES.entrySet()) {
            desc = desc.replace("L" + e.getKey() + ";", "L" + e.getValue() + ";");
        }
        return desc;
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain pd, byte[] bytes) {
        if (className == null) return null;
        List<Site> list = sites.get(className);
        if (list == null) return null;
        try {
            ClassReader cr = new ClassReader(bytes);
            ClassNode cn = new ClassNode();
            cr.accept(cn, 0);
            boolean changed = false;
            boolean production = className.startsWith("net/minecraft/class_");
            for (MethodNode m : cn.methods) {
                // in a shipped game, the table gives the named name (it only lists overloads whose descriptor fits)
                String name = production ? AgentNames.METHODS.get(className + "." + m.name + m.desc) : m.name;
                if (name == null) continue;
                for (Site s : list) {
                    if (s.name.equals(name) && (production || s.desc == null || s.desc.equals(m.desc))) {
                        s.apply.accept(m);
                        if (production) {
                            for (AbstractInsnNode insn : m.instructions.toArray()) {
                                if (insn instanceof MethodInsnNode call && HOOKS.equals(call.owner)) call.desc = toProduction(call.desc);
                            }
                        }
                        changed = true;
                    }
                }
            }
            if (!changed) return null;
            ClassWriter cw = new SafeWriter(cr, loader);
            cn.accept(cw);
            System.out.println("[Wraith] instrumented " + className);
            return cw.toByteArray();
        } catch (Throwable t) {
            System.err.println("[Wraith] transform of " + className + " failed: " + t);
            return null;
        }
    }

    // ------------------------------------------------------------------ the sites

    private record Site(String name, String desc, Consumer<MethodNode> apply) {}

    private Map<String, List<Site>> build() {
        Map<String, List<Site>> m = new HashMap<>();

        // frame
        add(m, "net/minecraft/client/MinecraftClient", "render", "(Z)V",
                mn -> headVoidCall(mn, call("onFrame", "()V")));
        // ESP glow outline
        add(m, "net/minecraft/client/MinecraftClient", "hasOutline", null,
                mn -> headEarlyReturn(mn, push(ALOAD, 1), "outline", "(" + ENTITY + ")Z", RET_TRUE));
        add(m, "net/minecraft/entity/Entity", "getTeamColorValue", "()I",
                RenderTransformer::teamColor);
        add(m, "net/minecraft/entity/Entity", "shouldRender", "(D)Z",
                mn -> headEarlyReturn(mn, join(push(ALOAD, 0), push(DLOAD, 1)), "espFar", "(" + ENTITY + "D)Z", RET_TRUE));
        // X-ray
        add(m, "net/minecraft/block/AbstractBlock$AbstractBlockState", "getAmbientOcclusionLightLevel", null,
                mn -> headEarlyReturn(mn, new InsnList(), "xrayOn", "()Z", RET_FLOAT1));
        add(m, "net/minecraft/client/render/WorldRenderer", "getLightmapCoordinates", null,
                mn -> headEarlyReturn(mn, new InsnList(), "xrayOn", "()Z", retInt(0xF000F0)));
        add(m, "net/minecraft/client/render/entity/EntityRenderDispatcher", "shouldRender", null,
                mn -> headEarlyReturn(mn, push(ALOAD, 1), "hideEntity", "(" + ENTITY + ")Z", RET_FALSE));
        add(m, "net/minecraft/client/render/block/BlockRenderManager", "renderBlock", null,
                RenderTransformer::renderBlock);
        add(m, "net/minecraft/client/render/block/BlockRenderManager", "renderFluid", null,
                mn -> headEarlyReturn(mn, new InsnList(), "xrayOn", "()Z", RET_VOID));
        // Freelook
        add(m, "net/minecraft/client/render/Camera", "update", null,
                mn -> tailVoidCall(mn, () -> {
                    InsnList l = join(push(ALOAD, 0), push(FLOAD, 5));
                    l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "cameraUpdate", "(Ljava/lang/Object;F)V", false));
                    return l;
                }));
        add(m, "net/minecraft/client/render/GameRenderer", "renderHand", null,
                mn -> headEarlyReturn(mn, new InsnList(), "renderHandCancel", "()Z", RET_VOID));
        add(m, "net/minecraft/entity/Entity", "changeLookDirection", "(DD)V",
                mn -> headEarlyReturn(mn, join(push(ALOAD, 0), push(DLOAD, 1), push(DLOAD, 3)), "changeLook", "(" + ENTITY + "DD)Z", RET_VOID));
        add(m, "net/minecraft/client/input/KeyboardInput", "tick", null,
                mn -> tailVoidCall(mn, () -> {
                    InsnList l = push(ALOAD, 0);
                    l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "freelookStill", "(Ljava/lang/Object;)V", false));
                    return l;
                }));
        add(m, "net/minecraft/client/Mouse", "updateMouse", null, RenderTransformer::updateMouse);
        return m;
    }

    private void add(Map<String, List<Site>> m, String owner, String name, String desc, Consumer<MethodNode> apply) {
        m.computeIfAbsent(owner, k -> new ArrayList<>()).add(new Site(name, desc, apply));
    }

    // ------------------------------------------------------------------ injection shapes

    /** Builds one of the constant-return endings an early-return uses. */
    private interface Ret {
        void emit(InsnList l);
    }

    private static final Ret RET_VOID = l -> l.add(new InsnNode(RETURN));
    private static final Ret RET_TRUE = l -> {
        l.add(new InsnNode(ICONST_1));
        l.add(new InsnNode(IRETURN));
    };
    private static final Ret RET_FALSE = l -> {
        l.add(new InsnNode(ICONST_0));
        l.add(new InsnNode(IRETURN));
    };
    private static final Ret RET_FLOAT1 = l -> {
        l.add(new InsnNode(FCONST_1));
        l.add(new InsnNode(FRETURN));
    };

    private static Ret retInt(int v) {
        return l -> {
            l.add(new LdcInsnNode(v));
            l.add(new InsnNode(IRETURN));
        };
    }

    /** {@code if (WraithHooks.<bridge>(<args>)) return <ret>;} at the method head. */
    private static void headEarlyReturn(MethodNode m, InsnList args, String bridge, String desc, Ret ret) {
        InsnList l = new InsnList();
        l.add(args);
        l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, bridge, desc, false));
        LabelNode end = new LabelNode();
        l.add(new JumpInsnNode(IFEQ, end));
        ret.emit(l);
        l.add(end);
        m.instructions.insert(l);
    }

    private static void headVoidCall(MethodNode m, InsnList call) {
        m.instructions.insert(call);
    }

    private static void tailVoidCall(MethodNode m, java.util.function.Supplier<InsnList> call) {
        for (AbstractInsnNode insn : m.instructions.toArray()) {
            if (insn.getOpcode() == RETURN) m.instructions.insertBefore(insn, call.get());
        }
    }

    private static InsnList call(String bridge, String desc) {
        InsnList l = new InsnList();
        l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, bridge, desc, false));
        return l;
    }

    private static InsnList push(int op, int slot) {
        InsnList l = new InsnList();
        l.add(new VarInsnNode(op, slot));
        return l;
    }

    private static InsnList join(InsnList... parts) {
        InsnList l = new InsnList();
        for (InsnList p : parts) l.add(p);
        return l;
    }

    // --- the two sites that need a tailored body ---

    /** {@code if (WraithHooks.hasOutlineColor(this)) return WraithHooks.outlineColor(this);} */
    private static void teamColor(MethodNode m) {
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 0));
        l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "hasOutlineColor", "(" + ENTITY + ")Z", false));
        LabelNode end = new LabelNode();
        l.add(new JumpInsnNode(IFEQ, end));
        l.add(new VarInsnNode(ALOAD, 0));
        l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "outlineColor", "(" + ENTITY + ")I", false));
        l.add(new InsnNode(IRETURN));
        l.add(end);
        m.instructions.insert(l);
    }

    /** {@code if (hideBlock(state,pos)) return; cull = cullFor(cull);} (state=1, pos=2, cull=6) */
    private static void renderBlock(MethodNode m) {
        InsnList l = new InsnList();
        l.add(new VarInsnNode(ALOAD, 1));
        l.add(new VarInsnNode(ALOAD, 2));
        l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "hideBlock", "(" + BLOCKSTATE + "Ljava/lang/Object;)Z", false));
        LabelNode end = new LabelNode();
        l.add(new JumpInsnNode(IFEQ, end));
        l.add(new InsnNode(RETURN));
        l.add(end);
        l.add(new VarInsnNode(ILOAD, 6));
        l.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "cullFor", "(Z)Z", false));
        l.add(new VarInsnNode(ISTORE, 6));
        m.instructions.insert(l);
    }

    /** {@code inMouse(true)} at head, {@code inMouse(false)} before each return. */
    private static void updateMouse(MethodNode m) {
        InsnList head = new InsnList();
        head.add(new InsnNode(ICONST_1));
        head.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "inMouse", "(Z)V", false));
        m.instructions.insert(head);
        for (AbstractInsnNode insn : m.instructions.toArray()) {
            if (insn.getOpcode() == RETURN) {
                InsnList tail = new InsnList();
                tail.add(new InsnNode(ICONST_0));
                tail.add(new MethodInsnNode(INVOKESTATIC, HOOKS, "inMouse", "(Z)V", false));
                m.instructions.insertBefore(insn, tail);
            }
        }
    }

    /** Never loads game classes to compute a common supertype (it would fail mid-launch); the inserted joins have empty stacks anyway. */
    private static final class SafeWriter extends ClassWriter {
        private final ClassLoader loader;

        SafeWriter(ClassReader cr, ClassLoader loader) {
            super(cr, COMPUTE_FRAMES | COMPUTE_MAXS);
            this.loader = loader;
        }

        @Override
        protected String getCommonSuperClass(String a, String b) {
            try {
                return super.getCommonSuperClass(a, b);
            } catch (Throwable t) {
                return "java/lang/Object";
            }
        }

        @Override
        protected ClassLoader getClassLoader() {
            return loader != null ? loader : RenderTransformer.class.getClassLoader();
        }
    }
}
