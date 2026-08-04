package os.simulator.process;

public enum ProcessType {
    SYSTEM(0),
    INTERACTIVE(1),
    BACKGROUND(2);

    private final int defaultQueueLevel;

    ProcessType(int defaultQueueLevel) {
        this.defaultQueueLevel = defaultQueueLevel;
    }

    public int getDefaultQueueLevel() {
        return defaultQueueLevel;
    }
}