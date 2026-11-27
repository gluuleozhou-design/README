package dev.wraith.injector.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Finds the bundled {@code wraith-agent.jar}.
 *
 * <p>In a packaged release the agent sits next to the injector; in development it is the output of
 * the {@code :agent} Gradle build. The locator checks the obvious places in order and returns the
 * first that exists, so neither the CLI nor the GUI has to be told where the agent is.</p>
 */
public final class AgentLocator {

    private AgentLocator() {
    }

    public static Path locate() {
        List<Path> candidates = new ArrayList<>();

        // 1. Explicit override.
        String prop = System.getProperty("wraith.agent.jar");
        if (prop != null && !prop.isBlank()) {
            candidates.add(Path.of(prop));
        }

        // 2. Next to the running injector jar.
        Path self = selfLocation();
        if (self != null) {
            Path dir = Files.isDirectory(self) ? self : self.getParent();
            if (dir != null) {
                candidates.add(dir.resolve("wraith-agent.jar"));
                candidates.add(dir.resolve("agent").resolve("wraith-agent.jar"));
                candidates.add(dir.resolve("lib").resolve("wraith-agent.jar"));
            }
        }

        // 3. The injector's data directory.
        candidates.add(Platform.dataDir().resolve("wraith-agent.jar"));

        // 4. Development: the :agent build output, relative to the working directory.
        candidates.addAll(globAgentBuild(Path.of("agent", "build", "libs")));
        candidates.addAll(globAgentBuild(Path.of("..", "agent", "build", "libs")));

        for (Path c : candidates) {
            try {
                if (c != null && Files.isRegularFile(c)) {
                    return c.toAbsolutePath().normalize();
                }
            } catch (Exception ignored) {
                // skip
            }
        }
        return null;
    }

    private static List<Path> globAgentBuild(Path libs) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(libs)) {
            return out;
        }
        try (Stream<Path> s = Files.list(libs)) {
            s.filter(p -> {
                String n = p.getFileName().toString();
                return n.startsWith("wraith-agent") && n.endsWith(".jar")
                        && !n.endsWith("-sources.jar") && !n.endsWith("-javadoc.jar");
            }).forEach(out::add);
        } catch (Exception ignored) {
            // ignore
        }
        return out;
    }

    private static Path selfLocation() {
        try {
            return Path.of(AgentLocator.class.getProtectionDomain()
                    .getCodeSource().getLocation().toURI());
        } catch (Exception e) {
            return null;
        }
    }
}
