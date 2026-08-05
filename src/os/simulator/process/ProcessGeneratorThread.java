package os.simulator.process;

import os.simulator.concurrency.InputBuffer;
import os.simulator.config.Config;
import os.simulator.core.SystemClock;
import os.simulator.resource.ResourceManager;
import os.simulator.memory.MemoryAccessType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.function.Consumer;

public final class ProcessGeneratorThread extends Thread {
    private static final int MIN_ARRIVAL_GAP_TICKS = 1;
    private static final int MAX_ARRIVAL_GAP_TICKS = 3;

    private static final int MIN_BURST_TIME = 4;
    private static final int MAX_BURST_TIME = 11;

    private static final int MIN_PAGE_COUNT = 6;
    private static final int MAX_PAGE_COUNT = 12;

    private static final int MIN_REFERENCE_LENGTH = 10;
    private static final int MAX_REFERENCE_LENGTH = 15;

    private static final int SYSTEM_PERCENTAGE = 20;
    private static final int INTERACTIVE_PERCENTAGE = 40;

    private static final int LOCALITY_PERCENTAGE = 75;

    private final InputBuffer inputBuffer;
    private final Random random;
    private final Consumer<String> logger;

    private volatile boolean running = true;
    private int nextPid = 1;

    public ProcessGeneratorThread(InputBuffer inputBuffer) {
        this(
                inputBuffer,
                new Random(),
                System.out::println
        );
    }

    public ProcessGeneratorThread(
            InputBuffer inputBuffer,
            Random random,
            Consumer<String> logger
    ) {
        this.inputBuffer = Objects.requireNonNull(
                inputBuffer,
                "Input buffer cannot be null"
        );

        this.random = Objects.requireNonNull(
                random,
                "Random generator cannot be null"
        );

        this.logger = Objects.requireNonNull(
                logger,
                "Logger cannot be null"
        );

        setName("Process-Generator-Thread");
    }

    public void shutdown() {
        running = false;
        interrupt();
    }

    @Override
    public void run() {
        int generatedCount = 0;

        try {
            while (running &&
                    generatedCount < Config.MAX_PROCESSES) {

                waitForNextArrival();

                if (!running) {
                    break;
                }

                PCB process = createRandomProcess(
                        SystemClock.getTick()
                );

                inputBuffer.put(process);
                generatedCount++;

                logger.accept(
                        "[GENERATOR] Created P" + process.pid +
                        " type=" + process.type +
                        " arrival=" + process.arrivalTick +
                        " burst=" + process.burstTime +
                        " priority=" + process.priority +
                        " pages=" + process.numPages +
                        " references=" +
                        process.pageReferenceString +
                        " accessTypes=" + process.memoryAccessTypes +
                        " maxDemand=" +
                        ResourceManager.formatVector(
                                process.maxDemand
                        )
                );
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            inputBuffer.markGeneratorFinished();

            logger.accept(
                    "[GENERATOR] Finished after creating " +
                    generatedCount + " process(es)"
            );
        }
    }

    private void waitForNextArrival()
            throws InterruptedException {

        int gapTicks = randomInRange(
                MIN_ARRIVAL_GAP_TICKS,
                MAX_ARRIVAL_GAP_TICKS
        );

        int targetTick =
                SystemClock.getTick() + gapTicks;

        SystemClock.awaitUntil(targetTick);
    }

    private PCB createRandomProcess(int arrivalTick) {
        int pid = nextPid++;
        ProcessType type = randomProcessType();

        int burstTime = randomInRange(
                MIN_BURST_TIME,
                MAX_BURST_TIME
        );

        int priority =
                type.getDefaultQueueLevel();

        int numberOfPages = randomInRange(
                MIN_PAGE_COUNT,
                MAX_PAGE_COUNT
        );

        int referenceLength = randomInRange(
                MIN_REFERENCE_LENGTH,
                MAX_REFERENCE_LENGTH
        );

        List<Integer> pageReferences =
                generatePageReferences(
                        numberOfPages,
                        referenceLength
                );

        List<MemoryAccessType> accessTypes =
                generateMemoryAccessTypes(
                        pageReferences.size()
                );

        int[] maxDemand =
                ResourceManager.randomMaxDemand(random);

        return new PCB(
                pid,
                type,
                arrivalTick,
                burstTime,
                priority,
                numberOfPages,
                pageReferences,
                accessTypes,
                maxDemand
        );
    }

    private ProcessType randomProcessType() {
        int roll = random.nextInt(100);

        if (roll < SYSTEM_PERCENTAGE) {
            return ProcessType.SYSTEM;
        }

        if (roll <
                SYSTEM_PERCENTAGE +
                INTERACTIVE_PERCENTAGE) {

            return ProcessType.INTERACTIVE;
        }

        return ProcessType.BACKGROUND;
    }

    private List<Integer> generatePageReferences(
            int numberOfPages,
            int length
    ) {
        List<Integer> references =
                new ArrayList<>(length);

        int currentPage = random.nextInt(numberOfPages);

        for (int i = 0; i < length; i++) {
            boolean chooseNearbyPage =
                    i > 0 &&
                    random.nextInt(100) <
                            LOCALITY_PERCENTAGE;

            if (chooseNearbyPage) {
                int movement = random.nextInt(3) - 1;

                currentPage = Math.floorMod(
                        currentPage + movement,
                        numberOfPages
                );
            } else {
                currentPage =
                        random.nextInt(numberOfPages);
            }

            references.add(currentPage);
        }

        return List.copyOf(references);
    }

    private int randomInRange(
            int minimum,
            int maximum
    ) {
        return minimum +
                random.nextInt(maximum - minimum + 1);
    }

    private List<MemoryAccessType> generateMemoryAccessTypes(int referenceCount) {

        List<MemoryAccessType> accessTypes =
                new ArrayList<>(referenceCount);

        boolean containsWrite = false;

        for (int i = 0; i < referenceCount; i++) {
            boolean write =
                    random.nextInt(100) <
                    Config.MEMORY_WRITE_PERCENTAGE;

            MemoryAccessType accessType =
                    write
                            ? MemoryAccessType.WRITE
                            : MemoryAccessType.READ;

            accessTypes.add(accessType);

            if (write) {
                containsWrite = true;
            }
        }

        if (!containsWrite && referenceCount > 0) {
            int writeIndex =
                    random.nextInt(referenceCount);

            accessTypes.set(
                    writeIndex,
                    MemoryAccessType.WRITE
            );
        }

        return accessTypes;
    }
}
