package org.pawling.economy;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/** One writer. Each entry is a complete immutable snapshot, so a newer pending
 * revision of the same file subsumes the older one. No world access here. */
final class SaveQueue implements AutoCloseable {
    interface Write { void run() throws IOException; }
    private final LinkedHashMap<Path,Write> pending=new LinkedHashMap<>();
    private final Thread thread;
    private final Logger log;
    private boolean closing;
    private volatile Throwable failed;
    private volatile long completed;
    SaveQueue(Logger log){
        this.log=log;
        thread=Thread.ofPlatform().name("Economy snapshots").start(this::drain);
    }
    synchronized void submit(Path key,Write write)throws IOException{
        if(closing || failed!=null)throw new IOException("Storage unavailable",failed);
        pending.put(key,write);
        notifyAll();
    }
    synchronized String status(){return "pending="+pending.size()+" written="+completed+" error="+failed;}
    boolean healthy(){return failed==null;}
    private void drain(){
        while(true){
            Map.Entry<Path,Write> item;
            synchronized(this){
                while(pending.isEmpty() && !closing)try{wait();}catch(InterruptedException ignored){}
                if(pending.isEmpty())return;
                item=pending.pollFirstEntry();
            }
            for(int attempt=1;;attempt++){
                try{item.getValue().run();completed++;failed=null;break;}
                catch(Exception e){
                    failed=e;
                    log.log(Level.SEVERE,"Cannot write "+item.getKey()+" (attempt "+attempt+")",e);
                    if(attempt>=4)return;
                    try{Thread.sleep(250L*attempt);}catch(InterruptedException ignored){}
                }
            }
        }
    }
    public void close(){
        synchronized(this){closing=true;notifyAll();}
        boolean interrupted=false;
        while(thread.isAlive())try{thread.join();}catch(InterruptedException e){interrupted=true;}
        if(interrupted)Thread.currentThread().interrupt();
        if(failed!=null)throw new IllegalStateException("Snapshot flush failed",failed);
    }
}
