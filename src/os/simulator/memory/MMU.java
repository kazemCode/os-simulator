package os.simulator.memory;

import os.simulator.config.Config;
import os.simulator.process.PCB;

import java.util.Objects;

public final class MMU {

    public enum AccessStatus {
        TLB_HIT,
        TLB_MISS,
        PAGE_FAULT
    }

    // address: (frame number, offset)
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
            return "(frame=" + frameNumber + ", offset=" + offset + ")";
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

    public MMU(TLB tlb, PhysicalMemory memory) {
        this.tlb = Objects.requireNonNull(
                tlb,
                "TLB cannot be null"
        );

        this.memory = Objects.requireNonNull(
                memory,
                "Physical memory cannot be null"
        );
    }

    // logic add. -> physical add. if possible
    public AccessResult access(
            PCB process,
            int page,
            int offset
    ) {
        validateAccess(process, page, offset);

        TLBEntry cachedEntry = tlb.lookup(process.pid, page);

        if (cachedEntry != null) {
            memory.touch(cachedEntry.frame);

            return new AccessResult(
                    AccessStatus.TLB_HIT,
                    new PhysicalAddress(cachedEntry.frame, offset),
                    0,
                    null
            );
        }

        PageTableEntry pageTableEntry = process.pageTable[page];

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

    private void validateAccess(
            PCB process,
            int page,
            int offset
    ) {
        Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        if (page < 0 || page >= process.pageTable.length) {
            throw new IndexOutOfBoundsException(
                    "Invalid page " + page +
                    " for process P" + process.pid
            );
        }

        if (offset < 0) {
            throw new IllegalArgumentException(
                    "Offset cannot be negative"
            );
        }
    }
}