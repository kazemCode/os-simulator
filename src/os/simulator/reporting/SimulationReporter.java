package os.simulator.reporting;

import os.simulator.core.SystemClock;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class SimulationReporter implements AutoCloseable {

    private static final class PendingEvent {
        private final int tick;
        private final String threadName;
        private final String message;

        private PendingEvent(
                int tick,
                String threadName,
                String message
        ) {
            this.tick = tick;
            this.threadName = threadName;
            this.message = message;
        }
    }

    private final PrintStream console;
    private final PrintStream file;

    private final Queue<PendingEvent> pendingEvents =
            new ConcurrentLinkedQueue<>();

    private final Object outputLock = new Object();

    public SimulationReporter(Path outputFile)
            throws IOException {

        Objects.requireNonNull(
                outputFile,
                "Output file path cannot be null"
        );

        this.console = System.out;

        this.file = new PrintStream(
                Files.newOutputStream(
                        outputFile,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.TRUNCATE_EXISTING,
                        StandardOpenOption.WRITE
                ),
                true,
                StandardCharsets.UTF_8
        );
    }

    private SimulationReporter(
            PrintStream console,
            PrintStream file
    ) {
        this.console = console;
        this.file = file;
    }

    public static SimulationReporter consoleOnly() {
        return new SimulationReporter(
                System.out,
                null
        );
    }

    public void recordEvent(String message) {
        Objects.requireNonNull(
                message,
                "Event message cannot be null"
        );

        pendingEvents.offer(
                new PendingEvent(
                        SystemClock.getTick(),
                        Thread.currentThread().getName(),
                        message
                )
        );
    }

    public void printHeader(String replacementPolicy) {
        writeBlock(
                List.of(
                        "========================================",
                        "Concurrent OS Simulator",
                        "Page replacement policy: " +
                                replacementPolicy,
                        "Worker threads: 4",
                        "Output file: output.txt",
                        "========================================"
                )
        );
    }

    public void printTick(
            int tick,
            String cpuActivity,
            String readyQueuesSnapshot,
            String resourceSnapshot,
            List<String> schedulerEvents
    ) {
        Objects.requireNonNull(
                cpuActivity,
                "CPU activity cannot be null"
        );

        Objects.requireNonNull(
                readyQueuesSnapshot,
                "Ready queue snapshot cannot be null"
        );

        Objects.requireNonNull(
                resourceSnapshot,
                "Resource snapshot cannot be null"
        );

        Objects.requireNonNull(
                schedulerEvents,
                "Scheduler events cannot be null"
        );

        List<String> lines = new ArrayList<>();

        lines.add("");
        lines.add(
                "================ TICK " +
                        tick +
                        " ================"
        );

        lines.add("CPU: " + cpuActivity);
        lines.add(readyQueuesSnapshot);
        lines.add("Resources: " + resourceSnapshot);

        boolean hasEvent = false;

        for (String event : schedulerEvents) {
            lines.add(event);
            hasEvent = true;
        }

        PendingEvent pendingEvent;

        while ((pendingEvent = pendingEvents.poll()) != null) {
            lines.add(
                    "[ASYNC@T" +
                            pendingEvent.tick +
                            "][" +
                            pendingEvent.threadName +
                            "] " +
                            pendingEvent.message
            );

            hasEvent = true;
        }

        if (!hasEvent) {
            lines.add("[EVENT] No event");
        }

        writeBlock(lines);
    }

    public void flushPendingEvents() {
        List<String> lines = new ArrayList<>();

        PendingEvent pendingEvent;

        while ((pendingEvent = pendingEvents.poll()) != null) {
            lines.add(
                    "[ASYNC@T" +
                            pendingEvent.tick +
                            "][" +
                            pendingEvent.threadName +
                            "] " +
                            pendingEvent.message
            );
        }

        if (!lines.isEmpty()) {
            writeBlock(lines);
        }
    }

    public void printFooter() {
        writeBlock(
                List.of(
                        "",
                        "========================================",
                        "All simulator threads have terminated",
                        "========================================"
                )
        );
    }

    private void writeBlock(List<String> lines) {
        synchronized (outputLock) {
            for (String line : lines) {
                console.println(line);

                if (file != null) {
                    file.println(line);
                }
            }

            console.flush();

            if (file != null) {
                file.flush();
            }
        }
    }

    @Override
    public void close() {
        flushPendingEvents();

        if (file != null) {
            file.close();
        }
    }
}