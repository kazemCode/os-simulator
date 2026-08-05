package os.simulator.config;

public class Config {

    public static final int TICK_DURATION_MS = 10;  
    public static final int RR_QUANTUM = 3;          
    public static final int CONTEXT_SWITCH_COST = 2;
    public static final int TLB_MISS_PENALTY = 1; 
    public static final int PAGE_LOAD_TICKS = 5;     
    public static final int MAX_PROCESSES = 15;
    public static final int PHYSICAL_FRAME_COUNT = 12;      
    public static final int TLB_CAPACITY = 3;        
    public static final int AGING_THRESHOLD = 20;
    public static final int RESOURCE_REQUEST_PERCENTAGE = 25;     
    public static final int DEADLOCK_CHECK_INTERVAL = 5;
    public static final int MEMORY_WRITE_PERCENTAGE = 30;

    private Config() {
    }
}
