package org.pawling.economy;

import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FridayTest {
    @Test void damageAndBallOdds() throws Exception {
        assertEquals(110,120-Encounters.incoming(true,1));
        assertEquals(119,120-Encounters.incoming(false,1));
        assertEquals(35,Encounters.incoming(true,3.5));
        assertArrayEquals(new int[]{45,65,85,100},java.util.stream.IntStream.rangeClosed(1,4).map(FieldGuide::commonPercent).toArray());
        for(var s:FieldGuide.load().values())for(int i=1;i<=4;i++)
            assertTrue(s.chance(i,s.hp())>=i*.25/(1+.38*s.tier()+Math.max(0,s.hp()-80)/150.0));
    }
    @Test void rapidSalesHaveOneScheduledFlushAndKeepSlotsSeparate(){
        for(int p=0;p<20;p++){
            var sales=new SaleBatch();
            assertTrue(sales.add(1,8));
            for(int n=0;n<100;n++)assertFalse(sales.add(1,1));
            assertFalse(sales.add(2,32));
            assertEquals(java.util.Map.of(1,108,2,32),sales.drain());
            assertTrue(sales.add(1,1));
            for(int n=0;n<10000;n++)sales.add(1,32);
            assertEquals(2304,sales.drain().get(1));
        }
    }
    @Test void movementChecksThePathNotJustTheEndpoint() throws Exception {
        var wall=new BoundingBox(2,0,-3,3,8,3);
        var roof=new BoundingBox(-3,2,-3,3,3,3);
        for(var form:FieldGuide.load().values()){
            var start=CreatureSpace.bounds(0,0,0,form.scale(),false);
            assertFalse(CreatureSpace.clear(start,5,0,0,q->!wall.overlaps(q)),form.id());
            assertTrue(CreatureSpace.clear(start,0,0,1,q->!wall.overlaps(q)));
            assertFalse(CreatureSpace.clear(start,0,4,0,q->!roof.overlaps(q)));
            assertFalse(CreatureSpace.clear(start,0,-1,0,q->q.getMinY()>=0));
        }
        assertTrue(roof.overlaps(CreatureSpace.bounds(0,0,0,1,true)));
    }
    @Test void storeAndDinerUseLastTwoProtectedBays(){
        assertEquals(40,Village.STORE+4);
        assertEquals(9,Village.STORE-Village.DINER);
        assertTrue(Landscape.town(-17,Village.STORE+4));
        assertEquals(9,Village.DINER-Village.ARMORY);
    }
}
