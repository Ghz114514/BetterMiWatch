package com.ghzzz.bmw.probe;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.List;
import java.util.ArrayList;

public class ProjectionPlanTest {
    private final Object a=new Object(),b=new Object(),c=new Object(),layout=new Object();
    private ProjectionPlan.Row app(Object r,String component,String pkg,long id){return new ProjectionPlan.Row(r,component,pkg,id,false);}
    private ProjectionPlan.Row special(){return new ProjectionPlan.Row(layout,null,null,99,true);}
    private List<ProjectionPlan.Row> rows(){return List.of(app(a,"demo.a/A","demo.a",1),app(b,"demo.b/B","demo.b",2),app(c,"demo.c/C","demo.c",3),special());}
    @Test public void selectedOnlyAndExactOriginalObjects(){
        List<ProjectionPlan.Row> source=rows();
        ArrayList<Object> result=ProjectionPlan.filter(source,"demo.b/B","demo.b");
        assertNotNull(result);assertEquals(3,result.size());
        assertSame(a,result.get(0));assertSame(c,result.get(1));assertSame(layout,result.get(2));
        assertEquals(4,source.size());assertSame(b,source.get(1).value());
        result.clear();assertEquals(4,source.size());
    }
    @Test public void noConfigOrNoMatchFailsOpen(){
        assertNull(ProjectionPlan.filter(rows(),null,null));
        assertNull(ProjectionPlan.filter(rows(),"demo.d/D","demo.d"));
        assertNull(ProjectionPlan.filter(rows(),"demo.b/B","demo.c"));
        assertNull(ProjectionPlan.filter(List.of(),"demo.b/B","demo.b"));
    }
    @Test public void duplicateIdOrComponentOrTargetPackageRejected(){
        assertNull(ProjectionPlan.filter(List.of(app(a,"demo.a/A","demo.a",1),app(b,"demo.b/B","demo.b",1),special()),"demo.b/B","demo.b"));
        assertNull(ProjectionPlan.filter(List.of(app(a,"demo.b/B","demo.b",1),app(b,"demo.b/B","demo.b",2),special()),"demo.b/B","demo.b"));
        assertNull(ProjectionPlan.filter(List.of(app(a,"demo.b/A","demo.b",1),app(b,"demo.b/B","demo.b",2),special()),"demo.b/B","demo.b"));
    }
    @Test public void unknownOrMultipleSpecialRejected(){
        assertNull(ProjectionPlan.filter(List.of(app(a,null,"demo.a",1),app(b,"demo.b/B","demo.b",2),special()),"demo.b/B","demo.b"));
        assertNull(ProjectionPlan.filter(List.of(app(a,"demo.a/A","demo.a",1),app(b,"demo.b/B","demo.b",2)),"demo.b/B","demo.b"));
        assertNull(ProjectionPlan.filter(List.of(app(a,"demo.a/A","demo.a",1),app(b,"demo.b/B","demo.b",2),special(),
            new ProjectionPlan.Row(new Object(),null,null,98,true)),"demo.b/B","demo.b"));
    }
    @Test public void membershipChangeUsesNewNativeSnapshot(){
        assertNull(ProjectionPlan.filter(List.of(app(a,"demo.a/A","demo.a",1),app(c,"demo.c/C","demo.c",3),special()),"demo.b/B","demo.b"));
        List<Object> restored=ProjectionPlan.filter(rows(),"demo.c/C","demo.c");
        assertNotNull(restored);assertSame(b,restored.get(1));
    }
}