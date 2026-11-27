/**
 * A stand-in "target JVM" for the self-test: it just stays alive so the injector can attach to it,
 * the same way a running Minecraft would. It prints its pid and then idles.
 */
public final class Idle {
    public static void main(String[] args) throws Exception {
        System.out.println("IDLE-UP pid=" + ProcessHandle.current().pid());
        System.out.flush();
        // Stay alive long enough for the injector to attach, then exit on its own as a safety net.
        Thread.sleep(600_000);
    }

    private Idle() {
    }
}
