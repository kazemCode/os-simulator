import java.util.LinkedList;

// classic producer-consumer problem
// synchronized + wait()/notifyAll() => monitor

public class InputBuffer {
    private final LinkedList<PCB> buffer = new LinkedList<>();
    private volatile boolean generatorFinished = false;

    public synchronized void put(PCB p) {
        buffer.addLast(p);
        notifyAll();
    }

    public synchronized PCB take() throws InterruptedException {
        while (buffer.isEmpty() && !generatorFinished) {
            wait(200); // with time to avoid deadlock in shutdown
        }
        if (buffer.isEmpty()) {
            return null;
        }
        return buffer.removeFirst();
    }

    public synchronized void markGeneratorFinished() {
        generatorFinished = true;
        notifyAll();
    }

    public synchronized boolean isEmptyAndFinished() {
        return buffer.isEmpty() && generatorFinished;
    }
}
