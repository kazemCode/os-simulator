package os.simulator.memory;

public class TLBEntry {
    public final int pid;
    public final int page;
    public final int frame;

    public TLBEntry(int pid, int page, int frame) {
        this.pid = pid;
        this.page = page;
        this.frame = frame;
    }
}