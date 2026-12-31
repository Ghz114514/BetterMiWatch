package com.ghzzz.bmw.probe;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import com.ghzzz.bmw.m.ProjectionSelections;

/** Pure conservative display projection. Never mutate input collection or row members. */
final class ProjectionPlan {
    record Row(Object value,String component,String pkg,long stableId,boolean special) {}
    static ArrayList<Object> filter(List<Row> rows,String selected,String selectedPkg) {
        if(selected==null||selectedPkg==null)return null;
        return filter(rows,Map.of(selected,selectedPkg));
    }
    static ArrayList<Object> filter(List<Row> rows,Map<String,String> selected) {
        if(selected==null||selected.isEmpty()||rows==null||rows.isEmpty())return null;
        HashSet<String> targetPkgs=new HashSet<>();
        for(var e:selected.entrySet())if(e.getKey()==null||e.getValue()==null||!targetPkgs.add(e.getValue()))return null;
        HashSet<Long> ids=new HashSet<>();HashSet<String> components=new HashSet<>(), matched=new HashSet<>(), packages=new HashSet<>();
        int specialCount=0;ArrayList<Object> out=new ArrayList<>(rows.size());
        for(Row r:rows){
            if(r==null||r.value()==null||!ids.add(r.stableId()))return null;
            if(r.special()){
                if(++specialCount!=1||r.component()!=null||r.pkg()!=null)return null;
                out.add(r.value());continue;
            }
            if(r.component()==null||r.pkg()==null||!components.add(r.component()))return null;
            if(targetPkgs.contains(r.pkg())&&!packages.add(r.pkg()))return null;
            if(selected.containsKey(r.component())){
                if(!r.pkg().equals(selected.get(r.component()))||!matched.add(r.component()))return null;
            }else out.add(r.value());
        }
        if(matched.size()!=selected.size()||packages.size()!=selected.size()||specialCount!=1||out.size()<2)return null;
        return out;
    }
}