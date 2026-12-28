package dev.dima.agenticcoder;

import org.junit.jupiter.api.Test;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProcessRunnerTest {

    @Test
    void capturesExitStatusAndOutput() throws Exception {
        ProcessRunner.Result result = ProcessRunner.run(
                new ProcessBuilder(javaExecutable(), "-version"), Duration.ofSeconds(10));

        assertEquals(0, result.exitCode());
        assertFalse(result.timedOut());
        assertTrue(result.output().contains("version"));
    }

    @Test
    void terminatesACommandThatExceedsItsDeadline() throws Exception {
        ProcessRunner.Result result = ProcessRunner.run(
                new ProcessBuilder(javaExecutable(), "-cp", childClasspath(), Sleeper.class.getName()),
                Duration.ofMillis(100));

        assertTrue(result.timedOut());
    }

    @Test
    void doesNotForwardUnapprovedEnvironmentVariables() throws Exception {
        ProcessBuilder builder = new ProcessBuilder(
                javaExecutable(), "-cp", childClasspath(), EnvironmentProbe.class.getName());
        builder.environment().put("TEST_SECRET", "not-for-child-processes");

        ProcessRunner.Result result = ProcessRunner.run(builder, Duration.ofSeconds(10));

        assertEquals(0, result.exitCode());
        assertEquals("false", result.output().trim());
    }

    private String javaExecutable() {
        String executable = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toString();
    }

    private String childClasspath() throws URISyntaxException {
        String testClasses = Path.of(Sleeper.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toString();
        String mainClasses = Path.of(ProcessRunner.class.getProtectionDomain()
                .getCodeSource().getLocation().toURI()).toString();
        return testClasses + java.io.File.pathSeparator + mainClasses;
    }

    public static final class Sleeper {
        public static void main(String[] args) throws InterruptedException {
            Thread.sleep(10_000);
        }
    }

    public static final class EnvironmentProbe {
        public static void main(String[] args) {
            System.out.print(System.getenv().containsKey("TEST_SECRET"));
        }
    }
}
