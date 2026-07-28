public final class SystemClock {
    private static volatile int tick = 0;

    private SystemClock() {}

    public static synchronized int advance() {
        /*if (!(Thread.currentThread() instanceof CPUSchedulerThread)) {
            throw new IllegalThreadStateException("Only \"CPU Scheduler Thread\" can increase tick!");
        }*/
        return ++tick;
    }

    public static int getTick() {
        return tick;
    }
}