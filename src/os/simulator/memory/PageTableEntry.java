package os.simulator.memory;

public class PageTableEntry {
    public volatile boolean valid = false;   
    public volatile int frameNumber = -1;    
    public volatile boolean dirty = false;   
}
