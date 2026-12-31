package com.ghzzz.bmw.probe;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A process-local cap for diagnostic events, no persisted or identifying data. */
final class ProbeBudget {
    private final int limit;
    private int total;
    private final Map<String,Integer> counts=new HashMap<>();
    ProbeBudget(int limit){ this.limit=limit; }
    synchronized boolean available(String event,int max){
        return total<limit && counts.getOrDefault(event,0)<max;
    }
    synchronized boolean take(String event,int max){
        if(!available(event,max)) return false;
        total++; counts.put(event,counts.getOrDefault(event,0)+1); return true;
    }
    static final class Once {
        private boolean consumed;
        synchronized boolean claim(){ if(consumed)return false; consumed=true; return true; }
    }
    static boolean matches(List<?> rows,int pos,Object record,long holderId,long recordId){
        return pos>=0 && pos<rows.size() && record!=null && rows.get(pos)==record && holderId==recordId;
    }
}