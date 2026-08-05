package os.simulator.memory;

import java.util.Objects;

public final class LRUPageReplacementPolicy
        implements PageReplacementPolicy {

    @Override
    public int selectVictimFrame(PhysicalMemory memory) {
        Objects.requireNonNull(
                memory,
                "Physical memory cannot be null"
        );

        int victimFrame = -1;
        long oldestAccessOrder = Long.MAX_VALUE;

        for (int frameNumber = 0;
             frameNumber < memory.frameCount();
             frameNumber++) {

            if (memory.isFrameFree(frameNumber)) {
                continue;
            }

            long lastAccessOrder =
                    memory.getLastAccessOrder(frameNumber);

            if (lastAccessOrder < oldestAccessOrder) {
                oldestAccessOrder = lastAccessOrder;
                victimFrame = frameNumber;
            }
        }

        if (victimFrame == -1) {
            throw new IllegalStateException(
                    "Cannot select an LRU victim from empty memory"
            );
        }

        return victimFrame;
    }

    @Override
    public String getName() {
        return "LRU";
    }
}