package os.simulator.io;

import os.simulator.process.PCB;

@FunctionalInterface
public interface PageLoadHandler {
    void completePageLoad(PCB process, int page);
}