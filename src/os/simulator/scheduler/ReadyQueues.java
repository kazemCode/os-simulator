package os.simulator.scheduler;

import os.simulator.config.Config;
import os.simulator.process.PCB;
import os.simulator.process.ProcessState;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.function.Consumer;

// synchronized (lock) -> mutex = simple monitor

public class ReadyQueues {
    private final LinkedList<PCB> systemQueue = new LinkedList<>();
    private final LinkedList<PCB> interactiveQueue = new LinkedList<>();
    private final LinkedList<PCB> backgroundQueue = new LinkedList<>();
    private final Object lock = new Object();

    public void enqueue(PCB p) {
        synchronized (lock) {
            removeInternal(p);
            p.state = ProcessState.READY;
            p.waitTicks = 0;
            queueFor(p).addLast(p);
        }
    }

    private LinkedList<PCB> queueFor(PCB p) {
        switch (p.currentQueueLevel) {
            case 0: return systemQueue;
            case 1: return interactiveQueue;
            default: return backgroundQueue;
        }
    }

    // fixed-Priority MLQ without removing the selected PCB
    public PCB peekNext() {
        synchronized (lock) {
            return findNextInternal();
        }
    }

    public PCB pollNext() {
        synchronized (lock) {
            PCB next = findNextInternal();

            if (next != null) {
                removeInternal(next);
            }

            return next;
        }
    }

    private PCB findNextInternal() {
        if (!systemQueue.isEmpty()) {
            return systemQueue.getFirst();
        }

        if (!interactiveQueue.isEmpty()) {
            return interactiveQueue.getFirst();
        }

        PCB shortest = null;
        for (PCB p : backgroundQueue) {
            if (shortest == null ||
                    p.remainingBurstTime < shortest.remainingBurstTime) {
                shortest = p;
            }
        }

        return shortest;
    }

    private void removeInternal(PCB p) {
        systemQueue.remove(p);
        interactiveQueue.remove(p);
        backgroundQueue.remove(p);
    }

    public void remove(PCB p) {
        synchronized (lock) {
            removeInternal(p);
        }
    }

    // avoid starvation pcbs with aging in every tick
    public void tickAging(Consumer<String> logger) {
        synchronized (lock) {

            List<PCB> promoteInteractiveToSystem = new ArrayList<>();
            for (PCB p : interactiveQueue) {
                p.waitTicks++;
                if (p.waitTicks >= Config.AGING_THRESHOLD) {
                    promoteInteractiveToSystem.add(p);
                }
            }
            for (PCB p : promoteInteractiveToSystem) {
                interactiveQueue.remove(p);
                p.currentQueueLevel = 0;
                p.waitTicks = 0;
                systemQueue.addLast(p);
                logger.accept("[AGING] P" + p.pid + " promoted: Interactive -> System");
            }

            List<PCB> promoteBackgroundToInteractive = new ArrayList<>();
            for (PCB p : backgroundQueue) {
                p.waitTicks++;
                if (p.waitTicks >= Config.AGING_THRESHOLD) {
                    promoteBackgroundToInteractive.add(p);
                }
            }
            for (PCB p : promoteBackgroundToInteractive) {
                backgroundQueue.remove(p);
                p.currentQueueLevel = 1;
                p.waitTicks = 0;
                interactiveQueue.addLast(p);
                logger.accept("[AGING] P" + p.pid + " promoted: Background -> Interactive");
            }

        }
    }

    public boolean allEmpty() {
        synchronized (lock) {
            return systemQueue.isEmpty() && interactiveQueue.isEmpty() && backgroundQueue.isEmpty();
        }
    }

    public String snapshot() {
        synchronized (lock) {
            return "System Queue: " + fmt(systemQueue) + "\n" +
                   "Interactive Queue: " + fmt(interactiveQueue) + "\n" +
                   "Background Queue: " + fmt(backgroundQueue);
        }
    }

    private String fmt(LinkedList<PCB> q) {
        if (q.isEmpty()) return "(empty)";
        StringBuilder sb = new StringBuilder();
        for (PCB p : q) sb.append("P").append(p.pid).append(" ");
        return sb.toString().trim();
    }
}
