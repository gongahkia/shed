package shed;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Cancellation signals immediately; potentially blocking resource closes run away from the EDT. */
final class VideoCancellation implements AutoCloseable {
    private volatile boolean cancelled;
    private final List<AutoCloseable> resources=new ArrayList<>();
    boolean cancelled(){return cancelled;}
    void check(){if(cancelled||Thread.currentThread().isInterrupted())throw new CancellationException();}
    void own(AutoCloseable resource){synchronized(resources){if(!cancelled){resources.add(resource);return;}}closeLater(List.of(resource));}
    private static void closeLater(List<AutoCloseable> resources){Thread.ofVirtual().name("shed-video-cancel").start(()->{for(var resource:resources)try{resource.close();}catch(Exception ignored){}});}
    @Override public void close(){List<AutoCloseable> closing;synchronized(resources){if(cancelled)return;cancelled=true;closing=List.copyOf(resources);resources.clear();}closeLater(closing);}
}
