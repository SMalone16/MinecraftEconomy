package org.pawling.economy;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.pawling.economy.Ledger.JobResult.*;

class JobChangeTest {
    @Test void leaveOrSwitchChargesExactlyOnce(@TempDir Path dir) throws Exception {
        Path file=dir.resolve("ledger.yml");
        UUID id=UUID.randomUUID();
        Ledger ledger=new Ledger(file,0,0);
        ledger.commit(id,new Rules.Account(1000,0,7,Set.of(),"start"),ledger.plots.getFirst().id());
        assertEquals(CHANGED,ledger.changeJob(id,Job.MINER,0));
        assertEquals(1000,ledger.accounts.get(id).cents());
        assertEquals(CHANGED,ledger.changeJob(id,Job.WARRIOR,0));
        assertEquals(UNCHANGED,ledger.changeJob(id,Job.WARRIOR,0));
        assertEquals(500,ledger.accounts.get(id).cents());
        assertEquals(CHANGED,ledger.changeJob(id,null,0));
        assertEquals(UNCHANGED,ledger.changeJob(id,null,0));
        Ledger saved=new Ledger(file,0,0);
        assertFalse(saved.jobs.containsKey(id));
        assertEquals(0,saved.accounts.get(id).cents());
        assertEquals(7,saved.accounts.get(id).placed());
        assertEquals(id,saved.owners.get(saved.plots.getFirst().id()));
        assertEquals(CHANGED,saved.changeJob(id,Job.FARMER,0));
        assertEquals(SHORT,saved.changeJob(id,null,0));
        assertEquals(SHORT,saved.changeJob(id,Job.HUNTER,0));
        assertEquals(Job.FARMER,saved.jobs.get(id));
    }
    @Test void failedSaveRestoresJobAndBalance(@TempDir Path dir) throws Exception {
        Path file=dir.resolve("ledger.yml");
        UUID id=UUID.randomUUID();
        Ledger ledger=new Ledger(file,0,0);
        ledger.commit(id,new Rules.Account(501,0,0,Set.of(),"start"),null);
        ledger.changeJob(id,Job.WARRIOR,0);
        Files.delete(file);
        Files.createDirectory(file);
        assertThrows(IOException.class,()->ledger.changeJob(id,null,0));
        assertEquals(Job.WARRIOR,ledger.jobs.get(id));
        assertEquals(501,ledger.accounts.get(id).cents());
    }
}
