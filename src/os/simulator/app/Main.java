package os.simulator.app;

import os.simulator.concurrency.InputBuffer;
import os.simulator.io.DiskIOThread;
import os.simulator.memory.FIFOPageReplacementPolicy;
import os.simulator.memory.LRUPageReplacementPolicy;
import os.simulator.memory.MMU;
import os.simulator.memory.MemoryManagerThread;
import os.simulator.memory.PageReplacementPolicy;
import os.simulator.memory.PhysicalMemory;
import os.simulator.memory.TLB;
import os.simulator.process.PCB;
import os.simulator.process.ProcessGeneratorThread;
import os.simulator.reporting.SimulationReporter;
import os.simulator.resource.ResourceManager;
import os.simulator.scheduler.CPUSchedulerThread;
import os.simulator.scheduler.ReadyQueues;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

public final class Main {

    private Main() {
    }

    public static void main(String[] args)
            throws InterruptedException, IOException {

        PageReplacementPolicy replacementPolicy =
                selectReplacementPolicy(args);

        try (SimulationReporter reporter =
                     new SimulationReporter(
                             Path.of("output.txt")
                     )) {

            Consumer<String> eventLogger =
                    reporter::recordEvent;

            InputBuffer inputBuffer =
                    new InputBuffer();

            ReadyQueues readyQueues =
                    new ReadyQueues();

            ConcurrentMap<Integer, PCB> processRegistry =
                    new ConcurrentHashMap<>();

            ResourceManager resourceManager =
                    new ResourceManager();

            TLB tlb =
                    new TLB();

            PhysicalMemory physicalMemory =
                    new PhysicalMemory();

            MMU mmu =
                    new MMU(
                            tlb,
                            physicalMemory,
                            replacementPolicy,
                            eventLogger
                    );

            DiskIOThread disk =
                    new DiskIOThread(
                            readyQueues,
                            mmu::completePageLoad,
                            eventLogger
                    );

            MemoryManagerThread memoryManager =
                    new MemoryManagerThread(
                            inputBuffer,
                            readyQueues,
                            mmu,
                            resourceManager,
                            processRegistry,
                            eventLogger
                    );

            ProcessGeneratorThread generator =
                    new ProcessGeneratorThread(
                            inputBuffer,
                            new Random(),
                            eventLogger
                    );

            CPUSchedulerThread scheduler =
                    new CPUSchedulerThread(
                            readyQueues,
                            mmu,
                            resourceManager,
                            disk,
                            inputBuffer,
                            memoryManager,
                            processRegistry,
                            reporter
                    );

            reporter.printHeader(
                    replacementPolicy.getName()
            );

            try {
                disk.start();
                memoryManager.start();
                generator.start();
                scheduler.start();

                scheduler.join();

            } finally {
                scheduler.shutdown();
                generator.shutdown();
                memoryManager.shutdown();
                disk.shutdown();

                scheduler.join();
                generator.join();
                memoryManager.join();
                disk.join();
            }

            reporter.flushPendingEvents();
            scheduler.printFinalSummary();
            reporter.printFooter();
        }
    }

    private static PageReplacementPolicy
    selectReplacementPolicy(String[] args) {

        if (args.length == 0 ||
                args[0].equalsIgnoreCase("fifo")) {

            return new FIFOPageReplacementPolicy();
        }

        if (args.length == 1 &&
                args[0].equalsIgnoreCase("lru")) {

            return new LRUPageReplacementPolicy();
        }

        throw new IllegalArgumentException(
                "Usage: Main [fifo|lru]"
        );
    }
}