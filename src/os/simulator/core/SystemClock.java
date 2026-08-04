package os.simulator.core;

public final class SystemClock {
    private static volatile int tick = 0;
    private static Thread owner;

    private SystemClock() {}

    public static synchronized void registerOwner(Thread thread) {
        if (thread == null) {
            throw new IllegalArgumentException("Clock owner cannot be null");
        }

        if (owner != null && owner != thread) {
            throw new IllegalStateException(
                    "System clock already has an owner: " + owner.getName()
            );
        }

        owner = thread;
    }

    public static synchronized int advance() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException(
                    "Only the registered scheduler thread can advance the clock"
            );
        }

        tick++;
        SystemClock.class.notifyAll();
        
        return tick;
    }

    public static synchronized void awaitUntil(int targetTick)
            throws InterruptedException {

        if (targetTick < 0) {
            throw new IllegalArgumentException(
                    "Target tick cannot be negative"
            );
        }

        while (tick < targetTick) {
            SystemClock.class.wait();
        }
    }

    public static int getTick() {
        return tick;
    }
}