package os.simulator.memory;

import os.simulator.config.Config;
import os.simulator.process.PCB;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

public final class MMU {

    public enum AccessStatus {
        TLB_HIT,
        TLB_MISS,
        PAGE_FAULT
    }

    public static final class PhysicalAddress {
        private final int frameNumber;
        private final int offset;

        private PhysicalAddress(int frameNumber, int offset) {
            this.frameNumber = frameNumber;
            this.offset = offset;
        }

        public int getFrameNumber() {
            return frameNumber;
        }

        public int getOffset() {
            return offset;
        }

        @Override
        public String toString() {
            return "(frame=" + frameNumber +
                    ", offset=" + offset + ")";
        }
    }

    public static final class AccessResult {
        private final AccessStatus status;
        private final PhysicalAddress physicalAddress;
        private final int penaltyTicks;
        private final TLBEntry evictedTlbEntry;

        private AccessResult(
                AccessStatus status,
                PhysicalAddress physicalAddress,
                int penaltyTicks,
                TLBEntry evictedTlbEntry
        ) {
            this.status = status;
            this.physicalAddress = physicalAddress;
            this.penaltyTicks = penaltyTicks;
            this.evictedTlbEntry = evictedTlbEntry;
        }

        public AccessStatus getStatus() {
            return status;
        }

        public PhysicalAddress getPhysicalAddress() {
            return physicalAddress;
        }

        public int getPenaltyTicks() {
            return penaltyTicks;
        }

        public TLBEntry getEvictedTlbEntry() {
            return evictedTlbEntry;
        }

        public boolean hasPhysicalAddress() {
            return physicalAddress != null;
        }
    }

    private final TLB tlb;
    private final PhysicalMemory memory;
    private final PageReplacementPolicy replacementPolicy;
    private final Consumer<String> logger;

    private final Map<Integer, PCB> processRegistry =
            new HashMap<>();

    public MMU(TLB tlb, PhysicalMemory memory) {
        this(
                tlb,
                memory,
                new FIFOPageReplacementPolicy(),
                System.out::println
        );
    }

    public MMU(
            TLB tlb,
            PhysicalMemory memory,
            PageReplacementPolicy replacementPolicy
    ) {
        this(
                tlb,
                memory,
                replacementPolicy,
                System.out::println
        );
    }

    public MMU(
            TLB tlb,
            PhysicalMemory memory,
            PageReplacementPolicy replacementPolicy,
            Consumer<String> logger
    ) {
        this.tlb = Objects.requireNonNull(
                tlb,
                "TLB cannot be null"
        );

        this.memory = Objects.requireNonNull(
                memory,
                "Physical memory cannot be null"
        );

        this.replacementPolicy = Objects.requireNonNull(
                replacementPolicy,
                "Page replacement policy cannot be null"
        );

        this.logger = Objects.requireNonNull(
                logger,
                "Logger cannot be null"
        );
    }

    public synchronized void registerProcess(PCB process) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        registerProcessInternal(process);
    }

    public synchronized AccessResult access(
            PCB process,
            int page,
            int offset
    ) {
        validateAccess(process, page, offset);
        registerProcessInternal(process);

        PageTableEntry pageTableEntry =
                process.pageTable[page];

        TLBEntry cachedEntry =
                tlb.lookup(process.pid, page);

        if (cachedEntry != null) {
            if (pageTableEntry.valid &&
                    pageTableEntry.frameNumber ==
                            cachedEntry.frame) {

                memory.touch(cachedEntry.frame);

                return new AccessResult(
                        AccessStatus.TLB_HIT,
                        new PhysicalAddress(
                                cachedEntry.frame,
                                offset
                        ),
                        0,
                        null
                );
            }

            tlb.invalidate(process.pid, page);
        }

        if (pageTableEntry.valid) {
            memory.touch(pageTableEntry.frameNumber);

            TLBEntry evictedEntry = tlb.put(
                    process.pid,
                    page,
                    pageTableEntry.frameNumber
            );

            return new AccessResult(
                    AccessStatus.TLB_MISS,
                    new PhysicalAddress(
                            pageTableEntry.frameNumber,
                            offset
                    ),
                    Config.TLB_MISS_PENALTY,
                    evictedEntry
            );
        }

        return new AccessResult(
                AccessStatus.PAGE_FAULT,
                null,
                0,
                null
        );
    }

    public synchronized void completePageLoad(
            PCB process,
            int page
    ) {
        validatePage(process, page);
        registerProcessInternal(process);

        PageTableEntry requestedPageEntry =
                process.pageTable[page];

        if (requestedPageEntry.valid) {
            logger.accept(
                    "[MMU] Page " + page +
                    " of P" + process.pid +
                    " is already resident in frame " +
                    requestedPageEntry.frameNumber
            );

            return;
        }

        Integer targetFrame =
                memory.allocateFreeFrame(
                        process.pid,
                        page
                );


        if (targetFrame == null) {
            targetFrame = replaceVictimPage(
                    process,
                    page
            );
        }

        requestedPageEntry.frameNumber = targetFrame;
        requestedPageEntry.dirty = false;
        requestedPageEntry.valid = true;

        tlb.invalidate(process.pid, page);

        logger.accept(
                "[MMU] Page " + page +
                " of P" + process.pid +
                " loaded into frame " + targetFrame
        );
    }

    public synchronized void markPageDirty(
            PCB process,
            int page
    ) {
        validatePage(process, page);
        registerProcessInternal(process);

        PageTableEntry pageTableEntry =
                process.pageTable[page];

        if (!pageTableEntry.valid ||
                pageTableEntry.frameNumber < 0) {

            throw new IllegalStateException(
                    "Cannot mark non-resident page dirty: " +
                    "P" + process.pid +
                    "/page" + page
            );
        }

        pageTableEntry.dirty = true;

        memory.markDirty(
                pageTableEntry.frameNumber
        );
    }

    public synchronized int releaseProcess(PCB process) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        tlb.invalidateProcess(process.pid);

        int releasedFrames =
                memory.freeAllFramesOf(process.pid);

        for (PageTableEntry entry : process.pageTable) {
            entry.valid = false;
            entry.frameNumber = -1;
            entry.dirty = false;
        }

        PCB registeredProcess =
                processRegistry.get(process.pid);

        if (registeredProcess == process) {
            processRegistry.remove(process.pid);
        }

        return releasedFrames;
    }

    public String getReplacementPolicyName() {
        return replacementPolicy.getName();
    }

    public synchronized int getUsedFrameCount() {
        return memory.usedFrameCount();
    }

    public int getFrameCount() {
        return memory.frameCount();
    }

    public synchronized String getTlbSnapshot() {
        return tlb.snapshot();
    }

    private int replaceVictimPage(
            PCB requestingProcess,
            int requestedPage
    ) {
        int victimFrame =
                replacementPolicy.selectVictimFrame(memory);

        int victimPid =
                memory.getOwnerPid(victimFrame);

        int victimPage =
                memory.getOwnerPage(victimFrame);

        boolean victimDirty =
                memory.isDirty(victimFrame);

        PCB victimProcess =
                processRegistry.get(victimPid);

        if (victimProcess == null) {
            throw new IllegalStateException(
                    "No registered PCB found for victim P" +
                    victimPid
            );
        }

        if (victimPage < 0 ||
                victimPage >= victimProcess.pageTable.length) {

            throw new IllegalStateException(
                    "Invalid victim page " + victimPage +
                    " for P" + victimPid
            );
        }

        PageTableEntry victimPageEntry =
                victimProcess.pageTable[victimPage];

        if (!victimPageEntry.valid ||
                victimPageEntry.frameNumber != victimFrame) {

            throw new IllegalStateException(
                    "Inconsistent mapping for victim P" +
                    victimPid +
                    " page " + victimPage +
                    " in frame " + victimFrame
            );
        }

        if (victimDirty || victimPageEntry.dirty) {
            logger.accept(
                    "[PAGE-OUT] Dirty page " +
                    victimPage + " of P" + victimPid +
                    " written back before eviction"
            );
        }

        victimPageEntry.valid = false;
        victimPageEntry.frameNumber = -1;
        victimPageEntry.dirty = false;

        tlb.invalidate(
                victimPid,
                victimPage
        );

        logger.accept(
                "[PAGE-REPLACEMENT] " +
                replacementPolicy.getName() +
                " selected frame " + victimFrame +
                ": evict P" + victimPid +
                "/page" + victimPage +
                " for P" + requestingProcess.pid +
                "/page" + requestedPage
        );

        memory.assignFrame(
                victimFrame,
                requestingProcess.pid,
                requestedPage
        );

        return victimFrame;
    }

    private void registerProcessInternal(PCB process) {
        PCB existing =
                processRegistry.get(process.pid);

        if (existing != null && existing != process) {
            throw new IllegalStateException(
                    "Another PCB is already registered with PID " +
                    process.pid
            );
        }

        processRegistry.put(
                process.pid,
                process
        );
    }

    private void validateAccess(
            PCB process,
            int page,
            int offset
    ) {
        validatePage(process, page);

        if (offset < 0) {
            throw new IllegalArgumentException(
                    "Offset cannot be negative"
            );
        }
    }

    private void validatePage(
            PCB process,
            int page
    ) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        if (page < 0 ||
                page >= process.pageTable.length) {

            throw new IndexOutOfBoundsException(
                    "Invalid page " + page +
                    " for process P" + process.pid
            );
        }
    }
}