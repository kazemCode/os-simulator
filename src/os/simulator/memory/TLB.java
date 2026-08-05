package os.simulator.memory;

import os.simulator.config.Config;

import java.util.LinkedList;
import java.util.ListIterator;

public final class TLB {
    private final int capacity;
    private final LinkedList<TLBEntry> entries = new LinkedList<>();

    public TLB() {
        this(Config.TLB_CAPACITY);
    }

    public TLB(int capacity) {
        if (capacity <= 0) {
            throw new IllegalArgumentException(
                    "TLB capacity must be greater than zero"
            );
        }

        this.capacity = capacity;
    }

    public synchronized TLBEntry lookup(int pid, int page) { 
        for (TLBEntry entry : entries) {
            if (entry.pid == pid && entry.page == page) {
                return entry;
            }
        }

        return null;
    }

    public synchronized TLBEntry put(int pid, int page, int frame) {
        ListIterator<TLBEntry> iterator = entries.listIterator();

        while (iterator.hasNext()) {
            TLBEntry current = iterator.next();

            if (current.pid == pid && current.page == page) {
                iterator.set(new TLBEntry(pid, page, frame));
                return null;
            }
        }

        TLBEntry evicted = null;

        if (entries.size() >= capacity) {
            evicted = entries.removeFirst(); 
        }

        entries.addLast(new TLBEntry(pid, page, frame));

        return evicted;
    }

    public synchronized boolean invalidate(int pid, int page) {
        return entries.removeIf(
                entry -> entry.pid == pid && entry.page == page
        );
    }

    public synchronized int invalidateProcess(int pid) {
        int previousSize = entries.size();

        entries.removeIf(entry -> entry.pid == pid);

        return previousSize - entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }

    public synchronized int size() {
        return entries.size();
    }

    public int capacity() {
        return capacity;
    }

    public synchronized String snapshot() {
        if (entries.isEmpty()) {
            return "(empty)";
        }

        StringBuilder result = new StringBuilder();

        for (TLBEntry entry : entries) {
            if (!result.isEmpty()) {
                result.append(" | ");
            }

            result.append("P")
                    .append(entry.pid)
                    .append(":page=")
                    .append(entry.page)
                    .append("->frame=")
                    .append(entry.frame);
        }

        return result.toString();
    }
}