package os.simulator.memory;

import os.simulator.concurrency.InputBuffer;
import os.simulator.core.SystemClock;
import os.simulator.process.PCB;
import os.simulator.process.ProcessState;
import os.simulator.resource.ResourceManager;
import os.simulator.scheduler.ReadyQueues;

import java.util.Objects;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

public final class MemoryManagerThread extends Thread {
    private final InputBuffer inputBuffer;
    private final ReadyQueues readyQueues;
    private final MMU mmu;
    private final ResourceManager resourceManager;
    private final ConcurrentMap<Integer, PCB> processRegistry;
    private final Consumer<String> logger;

    private volatile boolean running = true;
    private volatile boolean finished = false;

    public MemoryManagerThread(
            InputBuffer inputBuffer,
            ReadyQueues readyQueues,
            MMU mmu,
            ResourceManager resourceManager,
            ConcurrentMap<Integer, PCB> processRegistry
    ) {
        this(
                inputBuffer,
                readyQueues,
                mmu,
                resourceManager,
                processRegistry,
                System.out::println
        );
    }

    public MemoryManagerThread(
            InputBuffer inputBuffer,
            ReadyQueues readyQueues,
            MMU mmu,
            ResourceManager resourceManager,
            ConcurrentMap<Integer, PCB> processRegistry,
            Consumer<String> logger
    ) {
        this.inputBuffer = Objects.requireNonNull(
                inputBuffer,
                "Input buffer cannot be null"
        );

        this.readyQueues = Objects.requireNonNull(
                readyQueues,
                "Ready queues cannot be null"
        );

        this.mmu = Objects.requireNonNull(
                mmu,
                "MMU cannot be null"
        );

        this.resourceManager = Objects.requireNonNull(
                resourceManager,
                "Resource manager cannot be null"
        );

        this.processRegistry = Objects.requireNonNull(
                processRegistry,
                "Process registry cannot be null"
        );

        this.logger = Objects.requireNonNull(
                logger,
                "Logger cannot be null"
        );

        setName("Memory-Manager-Thread");
    }

    public void shutdown() {
        running = false;
        interrupt();
    }

    public boolean isFinished() {
        return finished;
    }

    @Override
    public void run() {
        try {
            while (running) {
                PCB process;

                try {
                    process = inputBuffer.take();
                } catch (InterruptedException exception) {
                    if (!running) {
                        break;
                    }

                    Thread.currentThread().interrupt();
                    break;
                }

                if (process == null) {
                    break;
                }

                try {
                    admitProcess(process);
                } catch (RuntimeException exception) {
                    process.state = ProcessState.TERMINATED;
                    process.completionTick =
                            SystemClock.getTick();

                    logger.accept(
                            "[MEMORY] Failed to admit P" +
                            process.pid + ": " +
                            exception.getMessage()
                    );
                }
            }
        } finally {
            finished = true;

            logger.accept(
                    "[MEMORY] Memory manager thread finished"
            );
        }
    }

    private void admitProcess(PCB process) {
        validateNewProcess(process);
        initializePageTable(process);

        PCB existingProcess =
                processRegistry.putIfAbsent(
                        process.pid,
                        process
                );

        if (existingProcess != null) {
            throw new IllegalStateException(
                    "Duplicate PID detected: " +
                    process.pid
            );
        }

        boolean registeredInMmu = false;
        boolean registeredInResourceManager = false;

        try {
            mmu.registerProcess(process);
            registeredInMmu = true;

            resourceManager.registerProcess(process);
            registeredInResourceManager = true;

            readyQueues.enqueue(process);

            logger.accept(
                    "[MEMORY] Admitted P" + process.pid +
                    " at Tick " + SystemClock.getTick() +
                    "; pages=" + process.numPages +
                    "; queue=" + process.type
            );

        } catch (RuntimeException exception) {

            readyQueues.remove(process);

            if (registeredInResourceManager) {
                resourceManager.unregisterProcess(process);
            }

            if (registeredInMmu) {
                mmu.releaseProcess(process);
            }

            processRegistry.remove(
                    process.pid,
                    process
            );

            process.state = ProcessState.NEW;

            throw exception;
        }
    }

    private void initializePageTable(PCB process) {
        for (PageTableEntry entry : process.pageTable) {
            if (entry == null) {
                throw new IllegalStateException(
                        "P" + process.pid +
                        " contains a null page-table entry"
                );
            }

            entry.valid = false;
            entry.frameNumber = -1;
            entry.dirty = false;
        }
    }

    private void validateNewProcess(PCB process) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        if (process.state != ProcessState.NEW) {
            throw new IllegalStateException(
                    "Only NEW processes can be admitted; P" +
                    process.pid + " is " + process.state
            );
        }

        if (process.numPages <= 0) {
            throw new IllegalArgumentException(
                    "P" + process.pid +
                    " must contain at least one page"
            );
        }

        if (process.pageTable.length !=
                process.numPages) {

            throw new IllegalStateException(
                    "Page-table size does not match numPages for P" +
                    process.pid
            );
        }

        for (int page :
                process.pageReferenceString) {

            if (page < 0 ||
                    page >= process.numPages) {

                throw new IllegalArgumentException(
                        "Invalid page reference " +
                        page + " in P" + process.pid
                );
            }
        }
    }
}