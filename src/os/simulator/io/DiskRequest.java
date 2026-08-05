package os.simulator.io;

import os.simulator.process.PCB;

import java.util.Objects;

public final class DiskRequest {
    private final PCB process;
    private final int page;
    private final int submittedTick;

    public DiskRequest(
            PCB process,
            int page,
            int submittedTick
    ) {
        this.process = Objects.requireNonNull(
                process,
                "Process cannot be null"
        );

        if (page < 0 || page >= process.pageTable.length) {
            throw new IndexOutOfBoundsException(
                    "Invalid page " + page +
                    " for process P" + process.pid
            );
        }

        if (submittedTick < 0) {
            throw new IllegalArgumentException(
                    "Submitted tick cannot be negative"
            );
        }

        this.page = page;
        this.submittedTick = submittedTick;
    }

    public PCB getProcess() {
        return process;
    }

    public int getPage() {
        return page;
    }

    public int getSubmittedTick() {
        return submittedTick;
    }

    @Override
    public String toString() {
        return "DiskRequest{" +
                "process=P" + process.pid +
                ", page=" + page +
                ", submittedTick=" + submittedTick +
                '}';
    }
}