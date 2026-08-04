package os.simulator.concurrency;

import os.simulator.process.PCB;

import java.util.LinkedList;

// classic producer-consumer problem
// synchronized + wait()/notifyAll() => monitor

public class InputBuffer {
    private final LinkedList<PCB> buffer = new LinkedList<>();
    private boolean generatorFinished = false;

    public synchronized void put(PCB p) {
        buffer.addLast(p);
        notifyAll();
    }

    public synchronized PCB take() throws InterruptedException {
        while (buffer.isEmpty() && !generatorFinished) {
            wait(); 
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
