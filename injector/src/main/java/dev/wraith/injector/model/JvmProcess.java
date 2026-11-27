package dev.wraith.injector.model;

/**
 * A live JVM the injector discovered and could attach to.
 *
 * @param pid          the attach id (process id as a string, as the Attach API reports it)
 * @param displayName  the VM descriptor's display name (main class + args, possibly truncated)
 * @param commandLine  the fullest command line we could read, else {@code displayName}
 * @param minecraft    details if this process is a Minecraft game, else {@code null}
 * @param attachable   whether the Attach API listed it as attachable in this session
 */
public record JvmProcess(
        String pid,
        String displayName,
        String commandLine,
        MinecraftInfo minecraft,
        boolean attachable) {

    public boolean isMinecraft() {
        return minecraft != null;
    }

    /** A short, human-friendly label for lists and logs. */
    public String label() {
        if (isMinecraft()) {
            String v = minecraft.version() == null ? "?" : minecraft.version();
            String l = minecraft.loader() == null ? "?" : minecraft.loader();
            return "Minecraft " + v + " (" + l + ")  pid " + pid;
        }
        String name = displayName == null || displayName.isBlank() ? "java" : displayName;
        if (name.length() > 60) {
            name = name.substring(0, 57) + "...";
        }
        return name + "  pid " + pid;
    }
}
