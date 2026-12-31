package com.ghzzz.bmw.probe;
import static org.junit.Assert.*;
import org.junit.Test;
import java.util.List;
import java.util.Map;
public class ProjectionPlanMultiTest {
    final Object a=new Object(),b=new Object(),c=new Object(),layout=new Object();
    ProjectionPlan.Row row(Object o,String pkg,long id){return new ProjectionPlan.Row(o,pkg+"/"+pkg+".Main",pkg,id,false);}
    final List<ProjectionPlan.Row> rows=List.of(row(a,"demo.a",1),row(b,"demo.b",2),row(c,"demo.c",3),
        new ProjectionPlan.Row(layout,null,null,9,true));
    @Test public void multipleSelectedOnlyPreservesIdentityOrderAndOriginal(){
        var result=ProjectionPlan.filter(rows,Map.of("demo.a/demo.a.Main","demo.a","demo.c/demo.c.Main","demo.c"));
        assertNotNull(result);assertEquals(2,result.size());assertSame(b,result.get(0));assertSame(layout,result.get(1));
        assertEquals(4,rows.size());assertSame(a,rows.get(0).value());assertSame(c,rows.get(2).value());
    }
    @Test public void absentOrDuplicateOrHideAllFailOpen(){
        assertNull(ProjectionPlan.filter(rows,Map.of()));
        assertNull(ProjectionPlan.filter(rows,Map.of("demo.a/demo.a.Main","demo.a","demo.z/demo.z.Main","demo.z")));
        assertNull(ProjectionPlan.filter(rows,Map.of("demo.a/demo.a.Main","demo.a","demo.a/demo.a.Other","demo.a")));
        assertNull(ProjectionPlan.filter(rows,Map.of("demo.a/demo.a.Main","demo.a","demo.b/demo.b.Main","demo.b","demo.c/demo.c.Main","demo.c")));
    }
    @Test public void fiftyPlusRowsHaveNoArtificialSelectionLimit(){
        var source=new java.util.ArrayList<ProjectionPlan.Row>();
        var selected=new java.util.HashMap<String,String>();
        for(int i=0;i<60;i++){
            String pkg="demo.app"+i;
            source.add(row(new Object(),pkg,i+1));
            if(i<56)selected.put(pkg+"/"+pkg+".Main",pkg);
        }
        source.add(new ProjectionPlan.Row(layout,null,null,999,true));
        var output=ProjectionPlan.filter(source,selected);
        assertNotNull(output);assertEquals(5,output.size());assertEquals(61,source.size());
        for(int j=0;j<4;j++)assertSame(source.get(56+j).value(),output.get(j));
        assertSame(layout,output.get(4));
    }
}