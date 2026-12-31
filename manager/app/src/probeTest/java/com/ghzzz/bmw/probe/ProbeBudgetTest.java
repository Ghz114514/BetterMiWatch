package com.ghzzz.bmw.probe;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

public class ProbeBudgetTest {
    @Test public void boundsBothPerEventAndProcess() {
        ProbeBudget b=new ProbeBudget(3);
        assertTrue(b.take("a",1)); assertFalse(b.take("a",1));
        assertTrue(b.take("b",5)); assertTrue(b.take("b",5));
        assertFalse(b.take("c",1));
    }
    @Test public void rejectsStalePositionAndHashCollision() {
        Object first=new String("same"),second=new String("same");
        List<?> rows=List.of(first,second);
        assertTrue(ProbeBudget.matches(rows,0,first,12,12));
        assertFalse(ProbeBudget.matches(rows,1,first,12,12));
        assertFalse(ProbeBudget.matches(rows,0,first,12,13));
        assertFalse(ProbeBudget.matches(rows,-1,first,12,12));
        assertFalse(ProbeBudget.matches(rows,2,first,12,12));
    }
    @Test public void barrierClaimsEachNaturalObservationOnlyOnce() {
        ProbeBudget.Once layout=new ProbeBudget.Once(), preDraw=new ProbeBudget.Once();
        assertTrue(layout.claim()); assertFalse(layout.claim());
        assertTrue(preDraw.claim()); assertFalse(preDraw.claim());
    }
    @Test public void onlyCountsWhenEmitting() {
        ProbeBudget b=new ProbeBudget(1);
        assertTrue(b.available("a",1)); assertTrue(b.available("a",1));
        assertTrue(b.take("a",1)); assertFalse(b.available("b",1));
    }
}