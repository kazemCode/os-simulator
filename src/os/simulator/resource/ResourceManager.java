package os.simulator.resource;

import os.simulator.process.PCB;
import os.simulator.process.ProcessState;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

public final class ResourceManager {

    public enum RequestStatus {
        GRANTED,
        BLOCKED,
        NO_REQUEST
    }

    public static final class DeadlockRecoveryResult {
        private final List<PCB> deadlockedProcesses;
        private final PCB victim;
        private final List<PCB> unblockedProcesses;

        private DeadlockRecoveryResult(
                List<PCB> deadlockedProcesses,
                PCB victim,
                List<PCB> unblockedProcesses
        ) {
            this.deadlockedProcesses =
                    List.copyOf(deadlockedProcesses);

            this.victim = victim;

            this.unblockedProcesses =
                    List.copyOf(unblockedProcesses);
        }

        public boolean hasRecovery() {
            return victim != null;
        }

        public List<PCB> getDeadlockedProcesses() {
            return deadlockedProcesses;
        }

        public PCB getVictim() {
            return victim;
        }

        public List<PCB> getUnblockedProcesses() {
            return unblockedProcesses;
        }
    }

    private final int[] totalInstances;
    private final int[] available;

    private final Map<Integer, PCB> processes =
            new LinkedHashMap<>();

    private final Map<Integer, int[]> pendingRequests =
            new LinkedHashMap<>();

    public ResourceManager() {
        int resourceCount = ResourceType.count();

        totalInstances = new int[resourceCount];
        available = new int[resourceCount];

        for (ResourceType type : ResourceType.values()) {
            int index = type.getIndex();
            int count = type.getTotalInstances();

            totalInstances[index] = count;
            available[index] = count;
        }
    }

    public synchronized void registerProcess(PCB process) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        validateProcessVectors(process);

        PCB existing = processes.get(process.pid);

        if (existing != null && existing != process) {
            throw new IllegalStateException(
                    "Another process is already registered with PID " +
                    process.pid
            );
        }

        processes.put(process.pid, process);
    }

    public synchronized RequestStatus requestResources(
            PCB process,
            int[] request
    ) {
        requireRegistered(process);
        validateRequest(process, request);

        if (pendingRequests.containsKey(process.pid)) {
            throw new IllegalStateException(
                    "Process P" + process.pid +
                    " already has a pending resource request"
            );
        }

        if (isZeroVector(request)) {
            return RequestStatus.NO_REQUEST;
        }

        if (canGrant(request)) {
            grantInternal(process, request);
            return RequestStatus.GRANTED;
        }

        pendingRequests.put(
                process.pid,
                Arrays.copyOf(request, request.length)
        );

        process.state = ProcessState.WAITING;

        return RequestStatus.BLOCKED;
    }

    public synchronized List<PCB> retryPendingRequests() {
        List<PCB> grantedProcesses = new ArrayList<>();

        Iterator<Map.Entry<Integer, int[]>> iterator =
                pendingRequests.entrySet().iterator();

        while (iterator.hasNext()) {
            Map.Entry<Integer, int[]> entry =
                    iterator.next();

            PCB process = processes.get(entry.getKey());

            if (process == null ||
                    process.state == ProcessState.TERMINATED) {

                iterator.remove();
                continue;
            }

            int[] request = entry.getValue();

            if (canGrant(request)) {
                grantInternal(process, request);
                iterator.remove();
                grantedProcesses.add(process);
            }
        }

        return grantedProcesses;
    }

    public synchronized List<PCB> detectDeadlockedProcesses() {
        List<PCB> candidates = new ArrayList<>();

        for (PCB process : processes.values()) {
            if (process.state != ProcessState.TERMINATED) {
                candidates.add(process);
            }
        }

        int[] work = Arrays.copyOf(
                available,
                available.length
        );

        boolean[] finish =
                new boolean[candidates.size()];

        for (int i = 0; i < candidates.size(); i++) {
            PCB process = candidates.get(i);
            finish[i] = isZeroVector(process.allocation);
        }

        boolean progress;

        do {
            progress = false;

            for (int i = 0; i < candidates.size(); i++) {
                if (finish[i]) {
                    continue;
                }

                PCB process = candidates.get(i);

                int[] request =
                        pendingRequests.get(process.pid);

                if (request == null) {
                    request =
                            new int[ResourceType.count()];
                }

                if (isLessThanOrEqual(request, work)) {
                    for (ResourceType type :
                            ResourceType.values()) {

                        int index = type.getIndex();

                        work[index] +=
                                process.allocation[index];
                    }

                    finish[i] = true;
                    progress = true;
                }
            }
        } while (progress);

        List<PCB> deadlockedProcesses =
                new ArrayList<>();

        for (int i = 0; i < candidates.size(); i++) {
            if (!finish[i]) {
                deadlockedProcesses.add(
                        candidates.get(i)
                );
            }
        }

        return List.copyOf(deadlockedProcesses);
    }

    public synchronized DeadlockRecoveryResult
    recoverDeadlockByTerminatingVictim() {

        List<PCB> deadlockedProcesses =
                detectDeadlockedProcesses();

        if (deadlockedProcesses.isEmpty()) {
            return new DeadlockRecoveryResult(
                    List.of(),
                    null,
                    List.of()
            );
        }

        PCB victim =
                selectRecoveryVictim(deadlockedProcesses);

        victim.state = ProcessState.TERMINATED;

        releaseAllInternal(victim);

        processes.remove(victim.pid);

        List<PCB> unblockedProcesses =
                retryPendingRequests();

        return new DeadlockRecoveryResult(
                deadlockedProcesses,
                victim,
                unblockedProcesses
        );
    }

    public synchronized void releaseAll(PCB process) {
        requireRegistered(process);
        releaseAllInternal(process);
    }

    public synchronized void unregisterProcess(PCB process) {
        requireRegistered(process);

        releaseAllInternal(process);
        processes.remove(process.pid);
    }

    public synchronized boolean hasPendingRequest(PCB process) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        return pendingRequests.containsKey(process.pid);
    }

    public synchronized int[] getPendingRequest(PCB process) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        int[] request = pendingRequests.get(process.pid);

        if (request == null) {
            return null;
        }

        return Arrays.copyOf(request, request.length);
    }

    public synchronized int[] getAvailableSnapshot() {
        return Arrays.copyOf(
                available,
                available.length
        );
    }

    public synchronized int[] getTotalInstancesSnapshot() {
        return Arrays.copyOf(
                totalInstances,
                totalInstances.length
        );
    }

    public synchronized String snapshot() {
        StringBuilder result = new StringBuilder();

        for (ResourceType type : ResourceType.values()) {
            if (result.length() > 0) {
                result.append("  ");
            }

            int index = type.getIndex();

            result.append(type.name())
                    .append("=")
                    .append(available[index])
                    .append("/")
                    .append(totalInstances[index]);
        }

        return result.toString();
    }

    public static int[] randomMaxDemand(Random random) {
        Objects.requireNonNull(
                random,
                "Random generator cannot be null"
        );

        int[] maxDemand =
                new int[ResourceType.count()];

        for (ResourceType type : ResourceType.values()) {
            maxDemand[type.getIndex()] =
                    random.nextInt(
                            type.getTotalInstances() + 1
                    );
        }

        return maxDemand;
    }

    public static String formatVector(int[] vector) {
        Objects.requireNonNull(
                vector,
                "Resource vector cannot be null"
        );

        if (vector.length != ResourceType.count()) {
            throw new IllegalArgumentException(
                    "Resource vector length must be " +
                    ResourceType.count()
            );
        }

        StringBuilder result =
                new StringBuilder("(");

        for (ResourceType type : ResourceType.values()) {
            if (result.length() > 1) {
                result.append(",");
            }

            result.append(type.name())
                    .append(":")
                    .append(vector[type.getIndex()]);
        }

        return result.append(")").toString();
    }

    private void grantInternal(
            PCB process,
            int[] request
    ) {
        for (ResourceType type : ResourceType.values()) {
            int index = type.getIndex();

            available[index] -= request[index];
            process.allocation[index] += request[index];
        }
    }

    private boolean canGrant(int[] request) {
        for (ResourceType type : ResourceType.values()) {
            int index = type.getIndex();

            if (request[index] > available[index]) {
                return false;
            }
        }

        return true;
    }

    private void releaseAllInternal(PCB process) {
        for (ResourceType type : ResourceType.values()) {
            int index = type.getIndex();

            available[index] += process.allocation[index];
            process.allocation[index] = 0;

            if (available[index] > totalInstances[index]) {
                throw new IllegalStateException(
                        "Available instances of " +
                        type.name() +
                        " exceeded the configured total"
                );
            }
        }

        pendingRequests.remove(process.pid);
    }

    private void validateProcessVectors(PCB process) {
        if (process.maxDemand.length != ResourceType.count()) {
            throw new IllegalArgumentException(
                    "Max-demand vector of P" +
                    process.pid +
                    " must contain " +
                    ResourceType.count() +
                    " values"
            );
        }

        if (process.allocation.length != ResourceType.count()) {
            throw new IllegalArgumentException(
                    "Allocation vector of P" +
                    process.pid +
                    " must contain " +
                    ResourceType.count() +
                    " values"
            );
        }

        for (ResourceType type : ResourceType.values()) {
            int index = type.getIndex();
            int maxDemand = process.maxDemand[index];
            int allocation = process.allocation[index];

            if (maxDemand < 0 ||
                    maxDemand > totalInstances[index]) {

                throw new IllegalArgumentException(
                        "Invalid max demand for " +
                        type.name() +
                        " in P" + process.pid
                );
            }

            if (allocation < 0 ||
                    allocation > maxDemand) {

                throw new IllegalArgumentException(
                        "Invalid allocation for " +
                        type.name() +
                        " in P" + process.pid
                );
            }
        }
    }

    private void validateRequest(
            PCB process,
            int[] request
    ) {
        Objects.requireNonNull(
                request,
                "Resource request cannot be null"
        );

        if (request.length != ResourceType.count()) {
            throw new IllegalArgumentException(
                    "Resource request must contain " +
                    ResourceType.count() +
                    " values"
            );
        }

        for (ResourceType type : ResourceType.values()) {
            int index = type.getIndex();
            int requested = request[index];

            if (requested < 0) {
                throw new IllegalArgumentException(
                        "Requested amount of " +
                        type.name() +
                        " cannot be negative"
                );
            }

            int remainingDemand =
                    process.maxDemand[index] -
                    process.allocation[index];

            if (requested > remainingDemand) {
                throw new IllegalArgumentException(
                        "P" + process.pid +
                        " requested more than its remaining demand for " +
                        type.name()
                );
            }
        }
    }

    private void requireRegistered(PCB process) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        PCB registered = processes.get(process.pid);

        if (registered != process) {
            throw new IllegalStateException(
                    "Process P" + process.pid +
                    " is not registered in ResourceManager"
            );
        }
    }

    private PCB selectRecoveryVictim(
            List<PCB> deadlockedProcesses
    ) {
        if (deadlockedProcesses.isEmpty()) {
            throw new IllegalArgumentException(
                    "Deadlocked process list cannot be empty"
            );
        }

        PCB selectedVictim = null;
        int largestAllocation = -1;

        for (PCB process : deadlockedProcesses) {
            int allocationCount =
                    totalAllocatedResources(process);

            if (selectedVictim == null ||
                    allocationCount > largestAllocation ||
                    allocationCount == largestAllocation &&
                            process.pid > selectedVictim.pid) {

                selectedVictim = process;
                largestAllocation = allocationCount;
            }
        }

        return selectedVictim;
    }

    private int totalAllocatedResources(PCB process) {
        int total = 0;

        for (int allocation : process.allocation) {
            total += allocation;
        }

        return total;
    }

    private boolean isLessThanOrEqual(
            int[] request,
            int[] work
    ) {
        for (ResourceType type : ResourceType.values()) {
            int index = type.getIndex();

            if (request[index] > work[index]) {
                return false;
            }
        }

        return true;
    }

    private boolean isZeroVector(int[] vector) {
        for (int value : vector) {
            if (value != 0) {
                return false;
            }
        }

        return true;
    }
}