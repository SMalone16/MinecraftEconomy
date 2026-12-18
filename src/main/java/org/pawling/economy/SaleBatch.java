package org.pawling.economy;

import java.util.LinkedHashMap;
import java.util.Map;

/** One pending task per open sell menu. Slot identities stay fixed for its lifetime. */
final class SaleBatch {
    private final Map<Integer,Integer> pending=new LinkedHashMap<>();
    boolean add(int slot,int quantity){
        boolean schedule=pending.isEmpty();
        pending.merge(slot,quantity,(a,b)->Math.min(36*64,a+b));
        return schedule;
    }
    Map<Integer,Integer> drain(){
        var batch=new LinkedHashMap<>(pending);
        pending.clear();
        return batch;
    }
}
