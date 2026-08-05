package os.simulator.scheduler;

import os.simulator.concurrency.InputBuffer;
import os.simulator.config.Config;
import os.simulator.core.SystemClock;
import os.simulator.io.DiskIOThread;
import os.simulator.memory.MMU;
import os.simulator.memory.MemoryManagerThread;
import os.simulator.process.PCB;
import os.simulator.process.ProcessState;
import os.simulator.resource.ResourceManager;
import os.simulator.reporting.SimulationReporter;
import os.simulator.memory.MemoryAccessType;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.ConcurrentMap;


public final class CPUSchedulerThread extends Thread {
    private final ReadyQueues readyQueues;
    private final MMU mmu;
    private final ResourceManager resourceManager;
    private final DiskIOThread disk;
    private final InputBuffer inputBuffer;
    private final MemoryManagerThread memoryManager;
    private final ConcurrentMap<Integer, PCB> processRegistry;
    private final SimulationReporter reporter;
    private final Random random = new Random();
    private volatile boolean running = true;
    private volatile boolean finished = false;

    private PCB currentProcess;

    private PCB contextSwitchTarget;
    private int contextSwitchTicksRemaining = 0;

    private String tickRunningProcess = "None";
    private String tickCpuState = "IDLE";
    private String tickPageFaultStatus = "None";

    private String tickDeadlockStatus =
            "Not checked this tick";

    private long tlbHits = 0;
    private long tlbMisses = 0;
    private long pageFaults = 0;
    private long contextSwitches = 0;

    private long deadlocksRecovered = 0;
    private long deadlockVictims = 0;

    private long completedNormally = 0;
    private long totalTurnaroundTime = 0;

    private long cpuIdleTicks = 0;

    private volatile boolean simulationCompleted = false;
    private boolean finalSummaryPrinted = false;

    public CPUSchedulerThread(
            ReadyQueues readyQueues,
            MMU mmu,
            ResourceManager resourceManager,
            DiskIOThread disk,
            InputBuffer inputBuffer,
            MemoryManagerThread memoryManager,
            ConcurrentMap<Integer, PCB> processRegistry
    ) {
        this(
                readyQueues,
                mmu,
                resourceManager,
                disk,
                inputBuffer,
                memoryManager,
                processRegistry,
                SimulationReporter.consoleOnly()
        );
    }

    public CPUSchedulerThread(
            ReadyQueues readyQueues,
            MMU mmu,
            ResourceManager resourceManager,
            DiskIOThread disk,
            InputBuffer inputBuffer,
            MemoryManagerThread memoryManager,
            ConcurrentMap<Integer, PCB> processRegistry,
            SimulationReporter reporter
    ) {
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

        this.disk = Objects.requireNonNull(
                disk,
                "Disk I/O thread cannot be null"
        );

        this.inputBuffer = Objects.requireNonNull(
                inputBuffer,
                "Input buffer cannot be null"
        );

        this.memoryManager = Objects.requireNonNull(
                memoryManager,
                "Memory manager thread cannot be null"
        );

        this.processRegistry = Objects.requireNonNull(
                processRegistry,
                "Process registry cannot be null"
        );

        this.reporter = Objects.requireNonNull(
                reporter,
                "Simulation reporter cannot be null"
        );

        setName("CPU-Scheduler-Thread");
    }

    public void shutdown() {
        running = false;
        interrupt();
    }

    public boolean isFinished() {
        return finished;
    }

    public synchronized void printFinalSummary() {
        if (!finished) {
            throw new IllegalStateException(
                    "Cannot print final summary before scheduler termination"
            );
        }

        if (!simulationCompleted) {
            throw new IllegalStateException(
                    "Simulation did not complete normally"
            );
        }

        if (finalSummaryPrinted) {
            return;
        }

        finalSummaryPrinted = true;

        reporter.printFinalSummary(
                SystemClock.getTick(),
                processRegistry.size(),
                completedNormally,
                deadlockVictims,
                deadlocksRecovered,
                cpuIdleTicks,
                contextSwitches,
                tlbHits,
                tlbMisses,
                pageFaults,
                calculateTlbHitRate(),
                calculateAverageTurnaroundTime()
        );
    }

    public PCB getCurrentProcess() {
        return currentProcess;
    }

    public boolean isContextSwitching() {
        return contextSwitchTarget != null;
    }

    @Override
    public void run() {
        SystemClock.registerOwner(Thread.currentThread());

        reporter.recordEvent(
                "[SCHEDULER] CPU scheduler registered as clock owner"
        );

        try {
            while (running) {
                int tick = SystemClock.advance();

                List<String> events = new ArrayList<>();

                tickRunningProcess = "None";
                tickCpuState = "IDLE";
                tickPageFaultStatus = "None";
                tickDeadlockStatus = "Not checked this tick";

                readyQueues.tickAging(events::add);

                enqueueGrantedResourceRequests(events);

                if (contextSwitchTarget != null) {
                    consumeContextSwitchTick(events);
                } else {
                    scheduleOrExecute(events);
                }

                if (tick % Config.DEADLOCK_CHECK_INTERVAL == 0) {
                    runDeadlockMonitor(tick, events);
                }

                if ("IDLE".equals(tickCpuState)) {
                    cpuIdleTicks++;
                }

                printTickSummary(tick, events);

                if (isSimulationComplete()) {
                    simulationCompleted = true;
                    events.clear();

                    reporter.recordEvent(
                            "[SCHEDULER] Simulation completion conditions met"
                    );

                    running = false;
                    break;
                }

                waitForNextWallClockTick();
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } finally {
            finished = true;

            reporter.recordEvent(
                    "[SCHEDULER] CPU scheduler thread finished"
            );
        }
    }

    private void scheduleOrExecute(List<String> events) {
        if (currentProcess == null) {
            beginContextSwitch(events);
            return;
        }

        PCB candidate = readyQueues.peekNext();

        if (shouldPreempt(currentProcess, candidate)) {
            events.add(
                    "[CPU] P" + currentProcess.pid +
                    " preempted by P" + candidate.pid
            );

            readyQueues.enqueue(currentProcess);
            currentProcess = null;

            beginContextSwitch(events);
            return;
        }

        executeCurrentProcessTick(events);
    }

    private boolean shouldPreempt(
            PCB runningProcess,
            PCB candidate
    ) {
        if (candidate == null) {
            return false;
        }

        if (candidate.currentQueueLevel <
                runningProcess.currentQueueLevel) {

            return true;
        }

        return candidate.currentQueueLevel == 2 &&
                runningProcess.currentQueueLevel == 2 &&
                candidate.remainingBurstTime <
                        runningProcess.remainingBurstTime;
    }

    private void beginContextSwitch(List<String> events) {
        PCB nextProcess = readyQueues.pollNext();

        if (nextProcess == null) {
            events.add("[CPU] Idle");
            return;
        }

        contextSwitchTarget = nextProcess;
        contextSwitchTicksRemaining =
                Config.CONTEXT_SWITCH_COST;

        contextSwitches++;

        events.add(
                "[CPU] Context switch started toward P" +
                nextProcess.pid +
                "; cost=" +
                Config.CONTEXT_SWITCH_COST +
                " tick(s)"
        );

        if (contextSwitchTicksRemaining > 0) {
            consumeContextSwitchTick(events);
        } else {
            completeContextSwitch(events);
        }
    }

    private void consumeContextSwitchTick(
            List<String> events
    ) {
        if (contextSwitchTarget == null) {
            throw new IllegalStateException(
                    "No context-switch target exists"
            );
        }

        if (contextSwitchTicksRemaining <= 0) {
            throw new IllegalStateException(
                    "Context-switch tick count is invalid"
            );
        }

        tickRunningProcess = "None";

        tickCpuState =
                "CONTEXT SWITCH -> P" +
                contextSwitchTarget.pid;

        int currentSwitchTick =
                Config.CONTEXT_SWITCH_COST -
                contextSwitchTicksRemaining +
                1;

        contextSwitchTicksRemaining--;

        events.add(
                "[CPU] Context switch tick " +
                currentSwitchTick + "/" +
                Config.CONTEXT_SWITCH_COST +
                " toward P" +
                contextSwitchTarget.pid
        );

        if (contextSwitchTicksRemaining == 0) {
            completeContextSwitch(events);
        }
    }

    private void completeContextSwitch(
            List<String> events
    ) {
        PCB selectedProcess = contextSwitchTarget;

        contextSwitchTarget = null;
        contextSwitchTicksRemaining = 0;

        if (selectedProcess == null) {
            throw new IllegalStateException(
                    "Cannot complete context switch without a target"
            );
        }

        if (selectedProcess.state ==
                ProcessState.TERMINATED) {

            events.add(
                    "[CPU] Context-switch target P" +
                    selectedProcess.pid +
                    " is already terminated"
            );

            return;
        }

        selectedProcess.state = ProcessState.RUNNING;
        selectedProcess.waitTicks = 0;

        currentProcess = selectedProcess;

        events.add(
                "[CPU] P" + selectedProcess.pid +
                " entered RUNNING state"
        );
    }

    private void executeCurrentProcessTick(
            List<String> events
    ) {
        PCB process = currentProcess;

        if (process == null) {
            throw new IllegalStateException(
                    "No running process exists"
            );
        }

        tickRunningProcess =
                "P" + process.pid;

        tickCpuState = "RUNNING";

        if (process.state != ProcessState.RUNNING) {
            throw new IllegalStateException(
                    "Current process P" +
                    process.pid +
                    " is not RUNNING"
            );
        }

        if (!handleResourceRequest(process, events)) {
            return;
        }

        int page = process.currentPageReference();

        MMU.AccessResult result =
                mmu.access(
                        process,
                        page,
                        0
                );

        switch (result.getStatus()) {
            case TLB_HIT:
                handleTlbHit(
                        process,
                        page,
                        result,
                        events
                );
                break;

            case TLB_MISS:
                handleTlbMiss(
                        process,
                        page,
                        result,
                        events
                );
                break;

            case PAGE_FAULT:
                handlePageFault(
                        process,
                        page,
                        events
                );
                break;

            default:
                throw new IllegalStateException(
                        "Unsupported MMU access status: " +
                        result.getStatus()
                );
        }

        if (currentProcess == process &&
                process.state == ProcessState.RUNNING) {

            updateRoundRobinQuantum(
                    process,
                    events
            );
        }
    }

    private boolean handleResourceRequest(
            PCB process,
            List<String> events
    ) {
        int[] request =
                createRandomResourceRequest(process);

        if (request == null) {
            return true;
        }

        ResourceManager.RequestStatus status =
                resourceManager.requestResources(
                        process,
                        request
                );

        switch (status) {
            case GRANTED:
                events.add(
                        "[RESOURCE] Request of P" +
                        process.pid +
                        " granted: " +
                        ResourceManager.formatVector(request)
                );

                return true;

            case BLOCKED:
                process.quantumUsed = 0;
                currentProcess = null;

                events.add(
                        "[RESOURCE] Request of P" +
                        process.pid +
                        " blocked: " +
                        ResourceManager.formatVector(request) +
                        "; process moved to WAITING"
                );

                return false;

            case NO_REQUEST:
                return true;

            default:
                throw new IllegalStateException(
                        "Unsupported resource request status: " +
                        status
                );
        }
    }

    private int[] createRandomResourceRequest(
            PCB process
    ) {
        if (random.nextInt(100) >=
                Config.RESOURCE_REQUEST_PERCENTAGE) {

            return null;
        }

        List<Integer> remainingResourceIndexes =
                new ArrayList<>();

        for (int index = 0;
            index < process.maxDemand.length;
            index++) {

            int remainingDemand =
                    process.maxDemand[index] -
                    process.allocation[index];

            if (remainingDemand > 0) {
                remainingResourceIndexes.add(index);
            }
        }

        if (remainingResourceIndexes.isEmpty()) {
            return null;
        }

        int selectedIndex =
                remainingResourceIndexes.get(
                        random.nextInt(
                                remainingResourceIndexes.size()
                        )
                );

        int remainingDemand =
                process.maxDemand[selectedIndex] -
                process.allocation[selectedIndex];

        int requestedAmount =
                1 + random.nextInt(remainingDemand);

        int[] request =
                new int[process.maxDemand.length];

        request[selectedIndex] = requestedAmount;

        return request;
    }

    private void handleTlbHit(
            PCB process,
            int page,
            MMU.AccessResult result,
            List<String> events
    ) {

        tlbHits++;

        events.add(
                "[MMU] TLB HIT for P" +
                process.pid +
                "/page" + page +
                " -> " +
                result.getPhysicalAddress()
        );

        MemoryAccessType accessType =
        process.currentMemoryAccessType();

        if (accessType == MemoryAccessType.WRITE) {
            mmu.markPageDirty(
                    process,
                    page
            );

            events.add(
                    "[MEMORY] WRITE by P" +
                    process.pid +
                    " on page " +
                    page +
                    "; page marked DIRTY"
            );
        }

        process.advancePageReference();

        process.remainingBurstTime--;

        events.add(
                "[CPU] P" + process.pid +
                " executed one burst tick; remaining=" +
                process.remainingBurstTime
        );

        if (process.remainingBurstTime <= 0) {
            terminateProcess(
                    process,
                    events
            );
        }
    }

    private void handleTlbMiss(
            PCB process,
            int page,
            MMU.AccessResult result,
            List<String> events
    ) {
        tlbMisses++;

        events.add(
                "[MMU] TLB MISS for P" +
                process.pid +
                "/page" + page +
                " -> " +
                result.getPhysicalAddress() +
                "; penalty=" +
                result.getPenaltyTicks() +
                " tick(s)"
        );

        if (result.getEvictedTlbEntry() != null) {
            events.add(
                    "[TLB] FIFO evicted P" +
                    result.getEvictedTlbEntry().pid +
                    "/page" +
                    result.getEvictedTlbEntry().page
            );
        }
    }

    private void handlePageFault(
            PCB process,
            int page,
            List<String> events
    ) {
        tlbMisses++;
        pageFaults++;

        tickPageFaultStatus =
                "P" + process.pid +
                " requested Page " + page;

        events.add(
                "[MMU] PAGE FAULT for P" +
                process.pid +
                "/page" + page
        );

        process.quantumUsed = 0;

        disk.submit(
                process,
                page
        );

        currentProcess = null;

        events.add(
                "[CPU] P" + process.pid +
                " moved to WAITING for disk I/O"
        );
    }

    private void updateRoundRobinQuantum(
            PCB process,
            List<String> events
    ) {
        if (process.currentQueueLevel != 1) {
            return;
        }

        process.quantumUsed++;

        if (process.quantumUsed <
                Config.RR_QUANTUM) {

            return;
        }

        PCB candidate = readyQueues.peekNext();

        boolean shouldRotate =
                candidate != null &&
                candidate.currentQueueLevel <=
                        process.currentQueueLevel;

        process.quantumUsed = 0;

        if (!shouldRotate) {
            events.add(
                    "[CPU] RR quantum reset for P" +
                    process.pid +
                    "; no equal-or-higher-priority competitor"
            );

            return;
        }

        readyQueues.enqueue(process);
        currentProcess = null;

        events.add(
                "[CPU] RR quantum expired for P" +
                process.pid +
                "; returned to Interactive queue"
        );
    }

    private void terminateProcess(
            PCB process,
            List<String> events
    ) {
        process.state = ProcessState.TERMINATED;
        process.completionTick =
                SystemClock.getTick();
        
        int turnaroundTime =
                process.completionTick -
                process.arrivalTick;

        completedNormally++;
        totalTurnaroundTime += turnaroundTime;

        process.quantumUsed = 0;
        process.waitTicks = 0;

        resourceManager.unregisterProcess(process);

        int releasedFrames =
                mmu.releaseProcess(process);

        currentProcess = null;

        events.add(
                "[CPU] P" + process.pid +
                " TERMINATED at Tick " +
                process.completionTick +
                "; turnaround=" +
                turnaroundTime +
                "; releasedFrames=" +
                releasedFrames
        );

        enqueueGrantedResourceRequests(events);
    }

    private void enqueueGrantedResourceRequests(
            List<String> events
    ) {
        List<PCB> grantedProcesses =
                resourceManager.retryPendingRequests();

        for (PCB process : grantedProcesses) {
            if (process.state ==
                    ProcessState.TERMINATED) {

                continue;
            }

            readyQueues.enqueue(process);

            events.add(
                    "[RESOURCE] Pending request of P" +
                    process.pid +
                    " granted; returned to READY"
            );
        }
    }

    private void runDeadlockMonitor(
            int tick,
            List<String> events
    ) {
        ResourceManager.DeadlockRecoveryResult result =
                resourceManager
                        .recoverDeadlockByTerminatingVictim();

        if (!result.hasRecovery()) {
            tickDeadlockStatus =
                    "No deadlock detected";

            return;
        }

        deadlocksRecovered++;
        deadlockVictims++;

        PCB victim = result.getVictim();

        tickDeadlockStatus =
                "Detected among: " +
                formatProcessLabels(
                        result.getDeadlockedProcesses()
                ) +
                " | Victim: P" +
                victim.pid;

        events.add(
                "[DEADLOCK] Detected among: " +
                formatProcessLabels(
                        result.getDeadlockedProcesses()
                )
        );

        readyQueues.remove(victim);

        if (currentProcess == victim) {
            currentProcess = null;
        }

        if (contextSwitchTarget == victim) {
            contextSwitchTarget = null;
            contextSwitchTicksRemaining = 0;
        }

        victim.completionTick = tick;
        victim.quantumUsed = 0;
        victim.waitTicks = 0;

        int releasedFrames =
                mmu.releaseProcess(victim);

        events.add(
                "[DEADLOCK] Victim P" +
                victim.pid +
                " terminated; releasedFrames=" +
                releasedFrames
        );

        for (PCB process :
                result.getUnblockedProcesses()) {

            if (process.state ==
                    ProcessState.TERMINATED) {

                continue;
            }

            readyQueues.enqueue(process);

            events.add(
                    "[DEADLOCK] P" +
                    process.pid +
                    " unblocked and returned to READY"
            );
        }
    }

    private String formatProcessLabels(
            List<PCB> processes
    ) {
        if (processes.isEmpty()) {
            return "(none)";
        }

        StringBuilder result =
                new StringBuilder();

        for (PCB process : processes) {
            if (result.length() > 0) {
                result.append(", ");
            }

            result.append("P")
                    .append(process.pid);
        }

        return result.toString();
    }

    private boolean isSimulationComplete() {
        if (!inputBuffer.isEmptyAndFinished()) {
            return false;
        }

        if (!memoryManager.isFinished()) {
            return false;
        }

        if (!readyQueues.allEmpty()) {
            return false;
        }

        if (currentProcess != null) {
            return false;
        }

        if (contextSwitchTarget != null) {
            return false;
        }

        if (disk.hasPendingOperations()) {
            return false;
        }

        for (PCB process : processRegistry.values()) {
            if (process.state !=
                    ProcessState.TERMINATED) {

                return false;
            }
        }

        return true;
    }

    private double calculateTlbHitRate() {
        long totalAccesses =
                tlbHits + tlbMisses;

        if (totalAccesses == 0) {
            return 0.0;
        }

        return 100.0 *
                tlbHits /
                totalAccesses;
    }

    private double calculateAverageTurnaroundTime() {
        if (completedNormally == 0) {
            return 0.0;
        }

        return (double) totalTurnaroundTime /
                completedNormally;
    }

    private void printTickSummary(
            int tick,
            List<String> events
    ) {
        reporter.printTick(
                tick,
                tickRunningProcess,
                tickCpuState,
                readyQueues.snapshot(),
                calculateTlbHitRate(),
                mmu.getTlbSnapshot(),
                mmu.getUsedFrameCount(),
                mmu.getFrameCount(),
                tlbHits,
                tlbMisses,
                pageFaults,
                tickPageFaultStatus,
                disk.snapshot(),
                contextSwitches,
                resourceManager.snapshot(),
                tickDeadlockStatus,
                events
        );
    }

    private void waitForNextWallClockTick()
            throws InterruptedException {

        if (Config.TICK_DURATION_MS <= 0) {
            return;
        }

        Thread.sleep(Config.TICK_DURATION_MS);
    }
}