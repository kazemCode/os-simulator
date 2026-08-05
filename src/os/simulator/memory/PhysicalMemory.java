package os.simulator.memory;

import os.simulator.config.Config;

public final class PhysicalMemory {
    private static final int FREE = -1;

    private final Frame[] frames;
    private long operationSequence = 0;

    private static final class Frame {
        private final int frameNumber;

        private int ownerPid = FREE;
        private int pageNumber = FREE;
        private boolean dirty = false;

        private long loadedOrder = FREE;
        private long lastAccessOrder = FREE;

        private Frame(int frameNumber) {
            this.frameNumber = frameNumber;
        }

        private boolean isFree() {
            return ownerPid == FREE;
        }

        private void reset() {
            ownerPid = FREE;
            pageNumber = FREE;
            dirty = false;
            loadedOrder = FREE;
            lastAccessOrder = FREE;
        }
    }

    public PhysicalMemory() {
        this(Config.PHYSICAL_FRAME_COUNT);
    }

    public PhysicalMemory(int frameCount) {
        if (frameCount <= 0) {
            throw new IllegalArgumentException(
                    "Physical memory must contain at least one frame"
            );
        }

        frames = new Frame[frameCount];

        for (int i = 0; i < frameCount; i++) {
            frames[i] = new Frame(i);
        }
    }

    public synchronized Integer allocateFreeFrame(int pid, int page) {
        validateMapping(pid, page);

        int existingFrame = findFrameInternal(pid, page);

        if (existingFrame != FREE) {
            touchInternal(frames[existingFrame]);
            return existingFrame;
        }

        for (Frame frame : frames) {
            if (frame.isFree()) {
                assignInternal(frame, pid, page);
                return frame.frameNumber;
            }
        }

        return null;
    }

    /**
     * Assigns a specific frame to a process page.
     *
     * This method will later be used after selecting a victim frame
     * during page replacement.
     */
    public synchronized void assignFrame(
            int frameNumber,
            int pid,
            int page
    ) {
        validateMapping(pid, page);

        Frame frame = getFrame(frameNumber);
        assignInternal(frame, pid, page);
    }

    public synchronized Integer findFrame(int pid, int page) {
        validateMapping(pid, page);

        int frameNumber = findFrameInternal(pid, page);

        return frameNumber == FREE ? null : frameNumber;
    }

    public synchronized void touch(int frameNumber) {
        Frame frame = getFrame(frameNumber);

        if (frame.isFree()) {
            throw new IllegalStateException(
                    "Cannot access free frame " + frameNumber
            );
        }

        touchInternal(frame);
    }

    public synchronized void markDirty(int frameNumber) {
        Frame frame = getFrame(frameNumber);

        if (frame.isFree()) {
            throw new IllegalStateException(
                    "Cannot mark free frame as dirty: " + frameNumber
            );
        }

        frame.dirty = true;
    }

    public synchronized boolean isDirty(int frameNumber) {
        return getFrame(frameNumber).dirty;
    }

    public synchronized boolean isFrameFree(int frameNumber) {
        return getFrame(frameNumber).isFree();
    }

    public synchronized int getOwnerPid(int frameNumber) {
        return getFrame(frameNumber).ownerPid;
    }

    public synchronized int getOwnerPage(int frameNumber) {
        return getFrame(frameNumber).pageNumber;
    }

    public synchronized long getLoadedOrder(int frameNumber) {
        return getFrame(frameNumber).loadedOrder;
    }

    public synchronized long getLastAccessOrder(int frameNumber) {
        return getFrame(frameNumber).lastAccessOrder;
    }

    public synchronized void freeFrame(int frameNumber) {
        getFrame(frameNumber).reset();
    }

    public synchronized int freeAllFramesOf(int pid) {
        int releasedFrames = 0;

        for (Frame frame : frames) {
            if (frame.ownerPid == pid) {
                frame.reset();
                releasedFrames++;
            }
        }

        return releasedFrames;
    }

    public synchronized int usedFrameCount() {
        int usedFrames = 0;

        for (Frame frame : frames) {
            if (!frame.isFree()) {
                usedFrames++;
            }
        }

        return usedFrames;
    }

    public int frameCount() {
        return frames.length;
    }

    public synchronized boolean isFull() {
        return usedFrameCount() == frames.length;
    }

    public synchronized String snapshot() {
        StringBuilder result = new StringBuilder();

        for (Frame frame : frames) {
            if (result.length() > 0) {
                result.append(" | ");
            }

            result.append("F")
                    .append(frame.frameNumber)
                    .append("=");

            if (frame.isFree()) {
                result.append("free");
            } else {
                result.append("P")
                        .append(frame.ownerPid)
                        .append("/page")
                        .append(frame.pageNumber);

                if (frame.dirty) {
                    result.append("*");
                }
            }
        }

        return result.toString();
    }

    private void assignInternal(Frame frame, int pid, int page) {
        long currentOrder = ++operationSequence;

        frame.ownerPid = pid;
        frame.pageNumber = page;
        frame.dirty = false;
        frame.loadedOrder = currentOrder;
        frame.lastAccessOrder = currentOrder;
    }

    private void touchInternal(Frame frame) {
        frame.lastAccessOrder = ++operationSequence;
    }

    private int findFrameInternal(int pid, int page) {
        for (Frame frame : frames) {
            if (frame.ownerPid == pid &&
                    frame.pageNumber == page) {
                return frame.frameNumber;
            }
        }

        return FREE;
    }

    private Frame getFrame(int frameNumber) {
        if (frameNumber < 0 || frameNumber >= frames.length) {
            throw new IndexOutOfBoundsException(
                    "Invalid frame number: " + frameNumber
            );
        }

        return frames[frameNumber];
    }

    private void validateMapping(int pid, int page) {
        if (pid < 0) {
            throw new IllegalArgumentException(
                    "PID cannot be negative"
            );
        }

        if (page < 0) {
            throw new IllegalArgumentException(
                    "Page number cannot be negative"
            );
        }
    }
}