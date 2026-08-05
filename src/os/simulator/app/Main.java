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
import os.simulator.resource.ResourceManager;
import os.simulator.scheduler.CPUSchedulerThread;
import os.simulator.scheduler.ReadyQueues;

import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;

public final class Main {

    private Main() {
    }

    public static void main(String[] args)
            throws InterruptedException {

        PageReplacementPolicy replacementPolicy =
                selectReplacementPolicy(args);

        Consumer<String> logger =
                System.out::println;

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
                        logger
                );

        DiskIOThread disk =
                new DiskIOThread(
                        readyQueues,
                        mmu::completePageLoad,
                        logger
                );

        MemoryManagerThread memoryManager =
                new MemoryManagerThread(
                        inputBuffer,
                        readyQueues,
                        mmu,
                        resourceManager,
                        processRegistry,
                        logger
                );

        ProcessGeneratorThread generator =
                new ProcessGeneratorThread(
                        inputBuffer,
                        new Random(),
                        logger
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
                        logger
                );

        logger.accept(
                "========================================"
        );

        logger.accept(
                "Concurrent OS Simulator"
        );

        logger.accept(
                "Page replacement policy: " +
                replacementPolicy.getName()
        );

        logger.accept(
                "Worker threads: 4"
        );

        logger.accept(
                "========================================"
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

        logger.accept("");
        logger.accept(
                "========================================"
        );

        logger.accept(
                "All simulator threads have terminated"
        );

        logger.accept(
                "========================================"
        );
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