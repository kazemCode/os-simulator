package os.simulator.memory;

import java.util.Objects;

public final class FIFOPageReplacementPolicy
        implements PageReplacementPolicy {

    @Override
    public int selectVictimFrame(PhysicalMemory memory) {
        Objects.requireNonNull(
                memory,
                "Physical memory cannot be null"
        );

        int victimFrame = -1;
        long oldestLoadedOrder = Long.MAX_VALUE;

        for (int frameNumber = 0;
             frameNumber < memory.frameCount();
             frameNumber++) {

            if (memory.isFrameFree(frameNumber)) {
                continue;
            }

            long loadedOrder =
                    memory.getLoadedOrder(frameNumber);

            if (loadedOrder < oldestLoadedOrder) {
                oldestLoadedOrder = loadedOrder;
                victimFrame = frameNumber;
            }
        }

        if (victimFrame == -1) {
            throw new IllegalStateException(
                    "Cannot select a FIFO victim from empty memory"
            );
        }

        return victimFrame;
    }

    @Override
    public String getName() {
        return "FIFO";
    }
}