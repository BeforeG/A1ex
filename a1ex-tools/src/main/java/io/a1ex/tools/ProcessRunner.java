package io.a1ex.tools;

import io.a1ex.common.error.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.*;

final class ProcessRunner {
    private ProcessRunner() {}

    static String run(Path root, List<String> command, int seconds) throws Exception {
        if (command.isEmpty() || seconds < 1 || seconds > 300) throw new ValidationException("Invalid command or timeout");
        var builder = new ProcessBuilder(command).directory(root.toFile()).redirectErrorStream(true);
        builder.environment().keySet().removeIf(k -> k.matches("(?i).*(KEY|TOKEN|SECRET|PASS|CREDENTIAL).*"));
        var process = builder.start();
        var output = new FutureTask<>(() -> {
            try (var in = process.getInputStream()) {
                byte[] bytes = in.readNBytes(65536);
                in.transferTo(OutputStream.nullOutputStream());
                return new String(bytes, StandardCharsets.UTF_8);
            }
        });
        try {
            process.getOutputStream().close();
            Thread.startVirtualThread(output);
            if (!process.waitFor(seconds, TimeUnit.SECONDS)) throw new TimeoutException("Command timeout");
            return "exit=" + process.exitValue() + "\n" + output.get(2, TimeUnit.SECONDS);
        } finally {
            terminate(process);
            output.cancel(true);
        }
    }

    static void terminate(Process process) {
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
    }
}
