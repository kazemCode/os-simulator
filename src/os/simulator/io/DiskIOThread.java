package os.simulator.io;

import os.simulator.config.Config;
import os.simulator.core.SystemClock;
import os.simulator.process.PCB;
import os.simulator.process.ProcessState;
import os.simulator.scheduler.ReadyQueues;

import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public final class DiskIOThread extends Thread {
    private final BlockingQueue<DiskRequest> requestQueue =
            new LinkedBlockingQueue<>();

    private final ReadyQueues readyQueues;
    private final PageLoadHandler pageLoadHandler;
    private final Consumer<String> logger;

    private final AtomicInteger pendingOperations =
            new AtomicInteger(0);

    private volatile boolean running = true;
    private volatile DiskRequest activeRequest;

    public DiskIOThread(
            ReadyQueues readyQueues,
            PageLoadHandler pageLoadHandler
    ) {
        this(
                readyQueues,
                pageLoadHandler,
                System.out::println
        );
    }

    public DiskIOThread(
            ReadyQueues readyQueues,
            PageLoadHandler pageLoadHandler,
            Consumer<String> logger
    ) {
        this.readyQueues = Objects.requireNonNull(
                readyQueues,
                "Ready queues cannot be null"
        );

        this.pageLoadHandler = Objects.requireNonNull(
                pageLoadHandler,
                "Page load handler cannot be null"
        );

        this.logger = Objects.requireNonNull(
                logger,
                "Logger cannot be null"
        );

        setName("Disk-IO-Thread");
    }

    public void submit(PCB process, int page) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        if (!running) {
            throw new IllegalStateException(
                    "Disk I/O thread is shutting down"
            );
        }

        if (process.state == ProcessState.TERMINATED) {
            throw new IllegalStateException(
                    "Cannot submit disk request for terminated process P" +
                    process.pid
            );
        }

        DiskRequest request = new DiskRequest(
                process,
                page,
                SystemClock.getTick()
        );

        process.state = ProcessState.WAITING;
        pendingOperations.incrementAndGet();
        requestQueue.offer(request);

        logger.accept(
                "[DISK] Page " + page +
                " requested by P" + process.pid +
                " at Tick " + request.getSubmittedTick()
        );
    }

    public boolean hasPendingOperations() {
        return pendingOperations.get() > 0;
    }

    public int getPendingOperationCount() {
        return pendingOperations.get();
    }

    public DiskRequest getActiveRequest() {
        return activeRequest;
    }

    public String snapshot() {
        DiskRequest request = activeRequest;

        if (request != null) {
            return "Loading P" +
                    request.getProcess().pid +
                    " / Page " +
                    request.getPage();
        }

        int pendingCount =
                pendingOperations.get();

        if (pendingCount > 0) {
            return pendingCount +
                    " operation(s) waiting";
        }

        return "Idle";
    }

    public void shutdown() {
        running = false;
        interrupt();
    }

    @Override
    public void run() {
        while (running) {
            try {
                DiskRequest request = requestQueue.take();
                activeRequest = request;

                try {
                    processRequest(request);
                } finally {
                    activeRequest = null;
                    pendingOperations.decrementAndGet();
                }

            } catch (InterruptedException exception) {
                if (!running) {
                    break;
                }
            } catch (RuntimeException exception) {
                logger.accept(
                        "[DISK] Operation failed: " +
                        exception.getMessage()
                );
            }
        }

        logger.accept("[DISK] Disk I/O thread stopped");
    }

    private void processRequest(DiskRequest request)
            throws InterruptedException {

        PCB process = request.getProcess();
        int page = request.getPage();

        int startTick = SystemClock.getTick();
        int completionTick =
                startTick + Config.PAGE_LOAD_TICKS;

        logger.accept(
                "[DISK] Loading page " + page +
                " for P" + process.pid +
                " started at Tick " + startTick +
                "; completion Tick=" + completionTick
        );

        SystemClock.awaitUntil(completionTick);

        if (process.state == ProcessState.TERMINATED) {
            logger.accept(
                    "[DISK] Page load ignored for P" +
                    process.pid +
                    " because the process is terminated"
            );

            return;
        }

        pageLoadHandler.completePageLoad(process, page);

        if (process.state == ProcessState.TERMINATED) {
            logger.accept(
                    "[DISK] P" + process.pid +
                    " terminated before returning to READY"
            );

            return;
        }

        readyQueues.enqueue(process);

        logger.accept(
                "[DISK] Page " + page +
                " loaded for P" + process.pid +
                " at Tick " + SystemClock.getTick() +
                "; process returned to READY"
        );
    }
}