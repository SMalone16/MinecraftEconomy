package org.pawling.economy;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PlaytestThreeTest {
    @Test void twentyFreshParcels(){
        var plots=Rules.parcels(0,0,java.util.List.of());
        assertEquals(20,plots.size());
        assertEquals(20,plots.stream().map(Rules.Plot::id).distinct().count());
        for(var p:plots)assertTrue(p.inside());
    }
    @Test void bestGuildRatesStillHavePositiveSpread(){
        for(long sale=1;sale<=1000000;sale*=10){
            long purchase=sale*2+1;
            assertTrue(Job.purchase(purchase,true)>Job.sale(sale,true));
        }
    }
}
