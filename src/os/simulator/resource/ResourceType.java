package os.simulator.resource;

public enum ResourceType {
    R1(0, 2),
    R2(1, 1),
    R3(2, 3);

    private final int index;
    private final int totalInstances;

    ResourceType(int index, int totalInstances) {
        this.index = index;
        this.totalInstances = totalInstances;
    }

    public int getIndex() {
        return index;
    }

    public int getTotalInstances() {
        return totalInstances;
    }

    public static int count() {
        return values().length;
    }
}