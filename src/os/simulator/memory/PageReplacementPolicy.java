package os.simulator.memory;

public interface PageReplacementPolicy {

    int selectVictimFrame(PhysicalMemory memory);
    String getName();
}