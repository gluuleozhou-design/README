# Building `wraith-agent.jar`

The agent is a tiny standalone jar, separate from the mod, carrying its own copy of ASM (it runs on
the system class loader at launch, before Fabric's class loader — and therefore before Fabric's ASM —
exists, so it can't borrow ASM from the game).

```sh
# 1. get ASM (tree API). Any recent 9.x works.
#    e.g. asm-9.7.jar and asm-tree-9.7.jar from https://repo1.maven.org/maven2/org/ow2/asm/
# 2. compile
javac -cp asm-9.7.jar:asm-tree-9.7.jar -d out $(find src -name '*.java')
# 3. unpack ASM into the output so it's shaded into the one jar
(cd out && jar xf ../asm-9.7.jar && jar xf ../asm-tree-9.7.jar)
# 4. jar it with the manifest
jar cfm wraith-agent.jar META-INF/MANIFEST.MF -C out .
```

Then launch the game with the flag added to the JVM arguments:

```
-javaagent:/path/to/wraith-agent.jar
```

In most launchers that's the instance's "JVM arguments" / "Java arguments" box. The mod itself loads
and runs normally without the flag; only the render-pipeline features (Freelook, X-ray, the
glow-outline ESP style) need the agent, and they stay off until it's present.

## Production (remapped) jars

The class and method names in `RenderTransformer` and in the mod's `dev/wraith/hook/Names.java` are
the **named** (dev-workspace) names. A shipped jar is remapped to intermediary names, so for a
production build replace each named identifier with its 1.21.4 intermediary name (e.g.
`net/minecraft/client/MinecraftClient` → `net/minecraft/class_310`, `attackCooldown` →
`field_####`). Those two files are the only places Minecraft identifiers appear.
