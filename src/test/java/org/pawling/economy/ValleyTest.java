package org.pawling.economy;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class ValleyTest {
    int y(int x,int z){return Valley.height(x,z,FieldGuide.habitat(x,z));}
    @Test void geographyAndTransit(){
        assertEquals(FieldGuide.Habitat.POND,FieldGuide.habitat(-13,-146));
        assertTrue(y(-13,-146)<60);
        assertTrue(Landscape.field(-22,-69));
        assertEquals(66,y(-22,-69));
        for(int sign:new int[]{-1,1})for(int z=-36;z<=36;z++){
            int peak=0;
            for(int x=19;x<=39;x++)assertEquals(66,y(x*sign,z));
            for(int x=40;x<=115;x++){
                int h=y(x*sign,z);
                assertTrue(Math.abs(h-y((x-1)*sign,z))<=1,"walkable slope at "+x+","+z);
                peak=Math.max(peak,h);
            }
            assertTrue(peak>=85 && peak<=97);
        }
        int swamp=0;
        for(int x=-32;x<=32;x++)for(int z=50;z<=175;z++){
            switch(FieldGuide.habitat(x,z)){case VERNAL,MAPLE,MARSH,SHRUB->swamp++;default->{}}
        }
        assertTrue(swamp>2000);
        for(int z=-158;z<=158;z++){
            assertEquals(-1,Railway.direction(9,z));
            assertEquals(1,Railway.direction(13,z));
            assertEquals(0,Railway.direction(11,z));
            for(int x=7;x<=15;x++)assertEquals(66,y(x,z));
        }
        assertEquals(0,Railway.direction(9,-159));
        assertEquals(0,Railway.direction(13,159));
        for(var p:Rules.parcels(0,0,List.of()))for(int x=p.minX();x<=p.maxX();x++)for(int z=p.minZ();z<=p.maxZ();z++)
            assertFalse(Landscape.town(x,z) || Landscape.platform(x,z) || Landscape.field(x,z),p.toString());
    }
    @Test void distributeWork(){
        for(int period:new int[]{5,15,20,30,100})for(int t=0;t<period;t++){
            int count=0;
            for(int b=0;b<96;b++)if(Swamp.due(t,b,period))count++;
            assertTrue(count<=Math.ceilDiv(96,period));
        }
        assertEquals(14,Encounters.range("Sunbeam"));
        assertEquals(4,Encounters.range("Bite"));
    }
    @Test void transferRebasesDaysAndOnlyResetsDeedsOnce(@TempDir Path dir)throws Exception{
        UUID id=UUID.randomUUID();
        var file=dir.resolve("ledger.yml");
        Files.writeString(dir.resolve("transfer.yml"),"""
            schema: 3
            origin:
              x: 0
              z: 0
            accounts:
              %s:
                name: Test
                cents: 12251
                day: 81
                placed: 7
                lumber: 4
            jobs:
              %s: MINER
            owners:
              parcel-1: %s
            """.formatted(id,id,id));
        Ledger restored=new Ledger(file,0,0);
        assertTrue(restored.owners.isEmpty());
        assertEquals(0,restored.accounts.get(id).day());
        assertEquals(4,restored.accounts.get(id).lumber());
        assertEquals(12251,restored.accounts.get(id).cents());
        assertEquals(Job.MINER,restored.jobs.get(id));
        restored.commit(id,restored.accounts.get(id),"parcel-2");
        assertEquals(id,new Ledger(file,0,0).owners.get("parcel-2"));
    }
    @Test void blockedDiskDoesNotBlockTransactionsAndShutdownFlushesLatest(@TempDir Path dir)throws Exception{
        var file=dir.resolve("ledger.yml");
        var ledger=new Ledger(file,0,0);
        var guide=FieldGuide.load();
        var book=new CollectionBook(dir,guide);
        var ids=new ArrayList<UUID>();
        var gate=new CountDownLatch(1);
        try(var q=new SaveQueue(Logger.getAnonymousLogger())){
            ledger.queue=book.queue=q;
            q.submit(dir,()->{try{gate.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
            try{
                for(int i=0;i<20;i++){
                    UUID id=UUID.randomUUID();ids.add(id);
                    ledger.commit(id,new Rules.Account(10000,0,1,Set.of(),"start"),null);
                    ledger.changeJob(id,Job.MINER,0);
                    ledger.changeJob(id,Job.FARMER,0);
                    ledger.changeJob(id,Job.FARMER,0);
                    var pet=new CollectionBook.Pet(UUID.randomUUID(),"lily",40,false);
                    book.change(id,null,pet);book.change(id,pet,pet.heal(34));
                }
                assertEquals(1,ledger.saved);
            }finally{gate.countDown();}
            q.flush();
            assertEquals(ledger.revision,ledger.saved);
            assertEquals(20,new Ledger(file,0,0).accounts.size());
            // Checkpointing leaves the writer open for play and another save.
            q.submit(file,()->Files.writeString(dir.resolve("again"),"ok"));
            q.flush();
            assertEquals("ok",Files.readString(dir.resolve("again")));
        }
        assertEquals(ledger.revision,ledger.saved);
        var reopened=new Ledger(file,0,0);
        var pets=new CollectionBook(dir,guide);
        for(var id:ids){
            assertEquals(9500,reopened.accounts.get(id).cents());
            assertEquals(Job.FARMER,reopened.jobs.get(id));
            assertEquals(34,pets.get(id).getFirst().hp());
        }
    }
}
