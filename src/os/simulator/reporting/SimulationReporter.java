package os.simulator.reporting;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.Locale;

public final class SimulationReporter implements AutoCloseable {

    private final PrintStream console;
    private final PrintStream file;
    private final Queue<String> pendingEvents =
            new ConcurrentLinkedQueue<>();

    private final Object outputLock = new Object();

    public SimulationReporter(Path outputFile)
            throws IOException {

        Objects.requireNonNull(
                outputFile,
                "Output file path cannot be null"
        );

        console = System.out;

        file = new PrintStream(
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

        pendingEvents.offer(message);
    }

    public void printHeader(String replacementPolicy) {
        writeBlock(
                List.of(
                        "========================================",
                        "Concurrent OS Simulator",
                        "Page Replacement Policy: " +
                                replacementPolicy,
                        "Worker Threads: 4",
                        "Output File: output.txt",
                        "========================================"
                )
        );
    }

    public void printTick(
            int tick,
            String runningProcess,
            String cpuState,
            String readyQueuesSnapshot,
            double tlbHitRate,
            String tlbSnapshot,
            int usedFrames,
            int totalFrames,
            long tlbHits,
            long tlbMisses,
            long pageFaults,
            String pageFaultStatus,
            String diskStatus,
            long contextSwitches,
            String resourceSnapshot,
            String deadlockStatus,
            List<String> schedulerEvents
    ) {
        List<String> lines = new ArrayList<>();

        lines.add("");
        lines.add("========================================");
        lines.add("SYSTEM CLOCK: " + tick);
        lines.add("========================================");
        lines.add("");

        lines.add("Running Process: " + runningProcess);
        lines.add("CPU State: " + cpuState);
        lines.add("");

        lines.add("--- READY QUEUES ---");
        lines.add(readyQueuesSnapshot);
        lines.add("");

        lines.add("--- MEMORY STATUS ---");
        lines.add(
                "TLB Hit Rate: " +
                        String.format(
                                Locale.ROOT,
                                "%.2f%%",
                                tlbHitRate
                        )
        );
        lines.add(
                "TLB Hits / Misses: " +
                        tlbHits + " / " + tlbMisses
        );
        lines.add("TLB Entries: " + tlbSnapshot);
        lines.add(
                "RAM Usage: " +
                        usedFrames +
                        " / " +
                        totalFrames +
                        " Frames"
        );
        lines.add("");

        lines.add("--- PAGE FAULT / DISK I/O ---");
        lines.add("Page Fault: " + pageFaultStatus);
        lines.add("Total Page Faults: " + pageFaults);
        lines.add("Disk: " + diskStatus);
        lines.add("");

        lines.add("--- RESOURCE STATUS ---");
        lines.add(resourceSnapshot);
        lines.add("");

        lines.add("--- DEADLOCK MONITOR ---");
        lines.add(deadlockStatus);
        lines.add("");

        lines.add("--- SCHEDULER STATUS ---");
        lines.add(
                "Context Switches: " +
                        contextSwitches
        );

        List<String> allEvents =
                new ArrayList<>(schedulerEvents);

        String pendingEvent;

        while ((pendingEvent = pendingEvents.poll()) != null) {
            allEvents.add(pendingEvent);
        }

        if (!allEvents.isEmpty()) {
            lines.add("");
            lines.add("--- EVENTS ---");

            for (String event : allEvents) {
                lines.add(event);
            }
        }

        lines.add("========================================");

        writeBlock(lines);
    }

    public void flushPendingEvents() {
        List<String> lines = new ArrayList<>();

        String event;

        while ((event = pendingEvents.poll()) != null) {
            lines.add(event);
        }

        if (!lines.isEmpty()) {
            writeBlock(lines);
        }
    }

    public void printFinalSummary(
            int finalTick,
            int totalProcesses,
            long completedNormally,
            long deadlockVictims,
            long deadlocksRecovered,
            long cpuIdleTicks,
            long contextSwitches,
            long tlbHits,
            long tlbMisses,
            long pageFaults,
            double tlbHitRate,
            double averageTurnaroundTime
    ) {
        writeBlock(
                List.of(
                        "",
                        "*****************************************",
                        "FINAL SIMULATION SUMMARY",
                        "*****************************************",
                        "Final System Clock: " + finalTick,
                        "Total Processes: " + totalProcesses,
                        "Completed Normally: " +
                                completedNormally,
                        "Deadlock Victims: " +
                                deadlockVictims,
                        "Deadlocks Recovered: " +
                                deadlocksRecovered,
                        "CPU Idle Ticks: " +
                                cpuIdleTicks,
                        "Context Switches: " +
                                contextSwitches,
                        "TLB Hits: " + tlbHits,
                        "TLB Misses: " + tlbMisses,
                        "TLB Hit Rate: " +
                                String.format(
                                        Locale.ROOT,
                                        "%.2f%%",
                                        tlbHitRate
                                ),
                        "Page Faults: " +
                                pageFaults,
                        "Average Turnaround Time (Normal Completions): " +
                                String.format(
                                        Locale.ROOT,
                                        "%.2f ticks",
                                        averageTurnaroundTime
                                ),
                        "*****************************************"
                )
        );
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