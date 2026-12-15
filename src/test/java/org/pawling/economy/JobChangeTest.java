package org.pawling.economy;

import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class JobChangeTest {
    @Test void switchPersistsAndFailedSaveRestoresPreviousJob(@TempDir Path dir) throws Exception {
        Path file=dir.resolve("ledger.yml");
        UUID id=UUID.randomUUID();
        Ledger ledger=new Ledger(file,0,0);
        assertTrue(ledger.selectJob(id,Job.MINER));
        assertTrue(ledger.selectJob(id,Job.WARRIOR));
        assertFalse(ledger.selectJob(id,Job.WARRIOR));
        assertEquals(Job.WARRIOR,new Ledger(file,0,0).jobs.get(id));
        Files.delete(file);
        Files.createDirectory(file);
        assertThrows(IOException.class,()->ledger.selectJob(id,Job.FARMER));
        assertEquals(Job.WARRIOR,ledger.jobs.get(id));
    }
}
