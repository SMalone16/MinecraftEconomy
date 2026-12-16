package org.pawling.economy;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class RulesTest {
    @Test void finesAreMarginalAndEscalate() {
        assertEquals(0,Rules.placementFine(0,5,5,2500,1500));
        assertEquals(2500,Rules.placementFine(5,1,5,2500,1500));
        assertEquals(4000,Rules.placementFine(6,1,5,2500,1500));
        assertEquals(6500,Rules.placementFine(4,3,5,2500,1500));
        assertEquals(12000,Rules.placementFine(5,3,5,2500,1500));
    }
    @Test void dayRollsForwardOnly() {
        UUID animal=UUID.randomUUID();
        var a=new Rules.Account(10000,5,6,Set.of(animal),"test");
        assertSame(a,a.atDay(4));
        assertSame(a,a.atDay(5));
        var next=a.atDay(6);
        assertEquals(10000,next.cents()); assertEquals(0,next.placed()); assertTrue(next.hunted().isEmpty());
        assertEquals(7500,a.place(1,2500).cents());
        assertThrows(IllegalArgumentException.class,()->a.change(-10001,"invalid"));
    }
    @Test void plotGeometryAndPrice() {
        var p=new Rules.Plot("test",32,-32,7);
        assertTrue(p.contains(29,-35)); assertFalse(p.contains(28,-35));
        assertEquals(441,p.squareFeet()); assertEquals(11025,p.price(25));
        var list=Rules.plots(0,0); assertEquals(24,list.size());
        Set<String> cells=new HashSet<>();
        for(var plot:list) for(int x=plot.x()-plot.side()/2;x<=plot.x()+plot.side()/2;x++) for(int z=plot.z()-plot.side()/2;z<=plot.z()+plot.side()/2;z++) {
            assertTrue(Math.abs(x)>12 || Math.abs(z)>12); assertTrue(cells.add(x+":"+z));
        }
    }
    @Test void newParcelsAreDisjointAndInsideNineMaps() {
        var legacy=new Rules.Plot("plot-1",32,32,7);
        var list=Rules.parcels(0,0,List.of(legacy));
        assertEquals(20,list.size()); assertTrue(list.contains(legacy));
        assertTrue(Rules.settlement(-192,191)); assertFalse(Rules.settlement(192,0));
        for(int i=0;i<list.size();i++){
            var p=list.get(i); assertTrue(p.inside()); assertTrue(p.width()<=64 && p.depth()<=64);
            if(!p.equals(legacy)) assertTrue(p.width()>0 && p.depth()>0);
            for(int j=i+1;j<list.size();j++) assertFalse(p.intersects(list.get(j)));
        }
        assertEquals(13500,Rules.labor(9000));
    }
    @Test void lumberPersistsUntilDayChanges() {
        var a=new Rules.Account(10000,1,0,Set.of(),"start").harvest();
        assertEquals(1,a.change(300,"sale").lumber());assertEquals(0,a.atDay(2).lumber());
    }
    @Test void moneyIsExact() { assertEquals("$110.25",Rules.money(11025)); assertEquals("$0.01",Rules.money(1)); }
    @Test void directionsRespectEdgesAndNegativeCoordinates(){
        var plot=new Rules.Plot("example",-20,30,8,10);
        assertTrue(plot.directions(-24,25).startsWith("Arrived"));
        assertEquals("5 east • 10 north",plot.directions(-25,40));
        assertEquals("10 west • 20 south",plot.directions(-10,10));
        assertEquals("10 south",plot.directions(-20,20));
    }
}
