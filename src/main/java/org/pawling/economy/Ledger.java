package org.pawling.economy;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;

/** Main-thread-owned storage. Atomic replacement of one small classroom snapshot.
 * Not atomic with Minecraft world/player inventory saves; back up both together. */
final class Ledger {
    final Map<UUID,Rules.Account> accounts=new HashMap<>();
    final Map<String,UUID> owners=new HashMap<>();
    final int originX,originZ;
    private final Path path;
    Ledger(Path path,int x,int z) throws IOException,InvalidConfigurationException {
        this.path=path;
        Files.createDirectories(path.getParent());
        YamlConfiguration yaml=new YamlConfiguration();
        if(Files.exists(path)) {
            yaml.load(path.toFile());
            if(yaml.getInt("schema")!=1 || !yaml.isInt("origin.x") || !yaml.isInt("origin.z")) throw new IOException("Unsupported or damaged ledger");
            originX=yaml.getInt("origin.x"); originZ=yaml.getInt("origin.z");
            ConfigurationSection a=yaml.getConfigurationSection("accounts");
            if(a!=null) for(String id:a.getKeys(false)) {
                String k="accounts."+id+".";
                if(!yaml.contains(k+"cents") || !yaml.contains(k+"day") || !yaml.contains(k+"placed")) throw new IOException("Incomplete account "+id);
                Set<UUID> hunted=new HashSet<>();
                for(String h:yaml.getStringList(k+"hunted")) hunted.add(UUID.fromString(h));
                accounts.put(UUID.fromString(id),new Rules.Account(yaml.getLong(k+"cents"),yaml.getLong(k+"day"),yaml.getInt(k+"placed"),hunted,yaml.getString(k+"last","")));
            }
            ConfigurationSection o=yaml.getConfigurationSection("owners");
            if(o!=null) for(String key:o.getKeys(false)) owners.put(key,UUID.fromString(o.getString(key)));
            Set<String> ids=new HashSet<>(); for(Rules.Plot p:Rules.plots(originX,originZ)) ids.add(p.id());
            if(!ids.containsAll(owners.keySet()) || !accounts.keySet().containsAll(owners.values())) throw new IOException("Invalid plot ownership");
        } else {
            originX=x; originZ=z; save();
        }
    }
    void commit(UUID id,Rules.Account value,String plot) throws IOException {
        Rules.Account previous=accounts.put(id,value);
        UUID oldOwner=plot==null?null:owners.put(plot,id);
        try { save(); }
        catch(IOException|RuntimeException failure) {
            if(previous==null) accounts.remove(id); else accounts.put(id,previous);
            if(plot!=null) { if(oldOwner==null) owners.remove(plot); else owners.put(plot,oldOwner); }
            throw failure;
        }
    }
    private void save() throws IOException {
        YamlConfiguration yaml=new YamlConfiguration();
        yaml.set("schema",1); yaml.set("origin.x",originX); yaml.set("origin.z",originZ);
        for(var entry:accounts.entrySet()) {
            String k="accounts."+entry.getKey()+".";
            Rules.Account a=entry.getValue();
            yaml.set(k+"cents",a.cents()); yaml.set(k+"day",a.day()); yaml.set(k+"placed",a.placed());
            yaml.set(k+"hunted",a.hunted().stream().map(UUID::toString).sorted().toList());
            yaml.set(k+"last",a.last());
        }
        owners.forEach((k,v)->yaml.set("owners."+k,v.toString()));
        Path temp=Files.createTempFile(path.getParent(),"ledger-", ".tmp");
        try {
            Files.writeString(temp,yaml.saveToString());
            Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
}
