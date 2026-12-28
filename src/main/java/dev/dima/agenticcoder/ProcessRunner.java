package dev.dima.agenticcoder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

final class ProcessRunner {

    private static final int MAX_OUTPUT_BYTES = 32 * 1024;

    private ProcessRunner() {}

    static Result run(ProcessBuilder builder, Duration timeout) throws IOException, InterruptedException {
        builder.redirectErrorStream(true);
        configureEnvironment(builder);
        Process process = builder.start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicReference<IOException> readError = new AtomicReference<>();
        Thread reader = Thread.ofVirtual().start(() -> drain(process.getInputStream(), output, readError));

        boolean completed;
        try {
            completed = process.waitFor(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
            if (!completed) {
                process.descendants().forEach(handle -> handle.destroyForcibly());
                process.destroyForcibly();
                process.waitFor();
                process.getInputStream().close();
            }
            reader.join(2_000);
            if (reader.isAlive()) {
                reader.interrupt();
                throw new IOException("Timed out while collecting process output");
            }
            if (completed && readError.get() != null) {
                throw readError.get();
            }
            return new Result(process.exitValue(), output.toString(StandardCharsets.UTF_8), !completed);
        } catch (InterruptedException e) {
            process.descendants().forEach(handle -> handle.destroyForcibly());
            process.destroyForcibly();
            reader.interrupt();
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    private static void configureEnvironment(ProcessBuilder builder) {
        Map<String, String> inherited = System.getenv();
        Map<String, String> environment = builder.environment();
        environment.clear();
        for (String name : List.of(
                "PATH", "JAVA_HOME", "HOME", "USER", "LOGNAME", "TMPDIR", "TMP", "TEMP",
                "LANG", "LC_ALL", "SYSTEMROOT", "WINDIR")) {
            String value = inherited.get(name);
            if (value != null) {
                environment.put(name, value);
            }
        }
        environment.put("CI", "true");
    }

    private static void drain(
            InputStream input, ByteArrayOutputStream output, AtomicReference<IOException> readError) {
        byte[] buffer = new byte[4096];
        int remaining = MAX_OUTPUT_BYTES;
        try (input) {
            int count;
            while ((count = input.read(buffer)) != -1) {
                int toStore = Math.min(count, remaining);
                if (toStore > 0) {
                    synchronized (output) {
                        output.write(buffer, 0, toStore);
                    }
                    remaining -= toStore;
                }
            }
            if (remaining == 0) {
                synchronized (output) {
                    output.write("\n[output truncated]\n".getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (IOException e) {
            readError.set(e);
        }
    }

    record Result(int exitCode, String output, boolean timedOut) {}
}
