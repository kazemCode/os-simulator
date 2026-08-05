package os.simulator.process;

import os.simulator.memory.PageTableEntry;
import os.simulator.memory.MemoryAccessType;

import java.util.List;

public class PCB {
    public final int pid;
    public final ProcessType type;
    public final int arrivalTick;
    public final int burstTime;
    public volatile int remainingBurstTime;
    public volatile ProcessState state;
    public final int priority;

    public final int numPages;
    public final List<Integer> pageReferenceString;
    public final List<MemoryAccessType> memoryAccessTypes; 
    public volatile int refIndex = 0;
    public final PageTableEntry[] pageTable;

    public final int[] maxDemand;
    public final int[] allocation;  

    public volatile int waitTicks = 0;      
    public volatile int quantumUsed = 0;    
    public volatile int completionTick = -1;

    public volatile int currentQueueLevel;

    public PCB(int pid, ProcessType type, int arrivalTick, int burstTime, int priority,
               int numPages, List<Integer> pageReferenceString, List<MemoryAccessType> memoryAccessTypes, int[] maxDemand) {
        this.pid = pid;
        this.type = type;
        this.arrivalTick = arrivalTick;
        this.burstTime = burstTime;
        this.remainingBurstTime = burstTime;
        this.priority = priority;
        state = ProcessState.NEW;
        this.numPages = numPages;
        if (pageReferenceString.size() != memoryAccessTypes.size()) {
            throw new IllegalArgumentException(
                    "Page references and memory access types " +
                    "must have the same size"
            );
        }
        this.pageReferenceString = List.copyOf(pageReferenceString);
        this.memoryAccessTypes = List.copyOf(memoryAccessTypes);
        this.pageTable = new PageTableEntry[numPages];
        for (int i = 0; i < numPages; i++) {
            this.pageTable[i] = new PageTableEntry();
        }
        this.maxDemand = maxDemand;
        this.allocation = new int[maxDemand.length];
        this.currentQueueLevel = type.getDefaultQueueLevel();
    }

    public synchronized int currentPageReference() {
        if (pageReferenceString.isEmpty()) {
            return 0;
        }
        return pageReferenceString.get(refIndex % pageReferenceString.size());
    }

    public synchronized MemoryAccessType currentMemoryAccessType() {

        if (memoryAccessTypes.isEmpty()) {
            return MemoryAccessType.READ;
        }

        return memoryAccessTypes.get(
                refIndex % memoryAccessTypes.size()
        );
    }

    public synchronized void advancePageReference() {
        if (!pageReferenceString.isEmpty()) {
            refIndex++;
        }
    }

    public String shortLabel() {
        return "P" + pid;
    }
}
