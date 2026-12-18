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
    final Map<UUID,String> names=new HashMap<>();
    final Map<UUID,Job> jobs=new HashMap<>();
    final int originX,originZ;
    final List<Rules.Plot> plots;
    final List<Rules.Plot> retired=new ArrayList<>();
    private final Path path;
    SaveQueue queue;
    volatile long saved;
    long revision;
    Ledger(Path path,int x,int z) throws IOException,InvalidConfigurationException {
        this.path=path;
        Files.createDirectories(path.getParent());
        YamlConfiguration yaml=new YamlConfiguration();
        Path transfer=path.resolveSibling("transfer.yml");
        boolean importing=!Files.exists(path) && Files.exists(transfer);
        if(importing || Files.exists(path)) {
            yaml.load((importing?transfer:path).toFile());
            if((yaml.getInt("schema")!=1 && yaml.getInt("schema")!=2 && yaml.getInt("schema")!=3) || !yaml.isInt("origin.x") || !yaml.isInt("origin.z")) throw new IOException("Unsupported or damaged ledger");
            originX=yaml.getInt("origin.x"); originZ=yaml.getInt("origin.z");
            ConfigurationSection a=yaml.getConfigurationSection("accounts");
            if(a!=null) for(String id:a.getKeys(false)) {
                String k="accounts."+id+".";
                if(!yaml.contains(k+"cents") || !yaml.contains(k+"day") || !yaml.contains(k+"placed")) throw new IOException("Incomplete account "+id);
                Set<UUID> hunted=new HashSet<>();
                for(String h:yaml.getStringList(k+"hunted")) hunted.add(UUID.fromString(h));
                if(yaml.isString(k+"name"))names.put(UUID.fromString(id),yaml.getString(k+"name"));
                accounts.put(UUID.fromString(id),new Rules.Account(yaml.getLong(k+"cents"),yaml.getLong(k+"day"),yaml.getInt(k+"placed"),hunted,yaml.getString(k+"last",""),yaml.getInt(k+"lumber",0)));
            }
            ConfigurationSection jobSection=yaml.getConfigurationSection("jobs");
            if(jobSection!=null) for(String id:jobSection.getKeys(false))jobs.put(UUID.fromString(id),Job.valueOf(jobSection.getString(id)));
            if(importing){
                if(originX!=0 || originZ!=0 || yaml.getInt("schema")!=3 || !accounts.keySet().containsAll(jobs.keySet()))
                    throw new IOException("Unsupported transfer");
                // A new world starts at day zero. Keep counters until the first sunrise.
                accounts.replaceAll((id,v)->new Rules.Account(v.cents(),0,v.placed(),v.hunted(),v.last(),v.lumber()));
                plots=Rules.parcels(0,0,List.of());
                save();
                return;
            }
            ConfigurationSection o=yaml.getConfigurationSection("owners");
            if(o!=null) for(String key:o.getKeys(false)) owners.put(key,UUID.fromString(o.getString(key)));
            if(yaml.getInt("schema")==1) {
                List<Rules.Plot> legacy=Rules.plots(originX,originZ).stream().filter(p->owners.containsKey(p.id())).toList();
                if(legacy.stream().anyMatch(p->!p.inside()) || Math.abs((long)originX)>179 || Math.abs((long)originZ)>179)
                    throw new IOException("Legacy town/deeds outside new origin-centered economy; keep backup and use a fresh playtest world or manually migrate.");
                plots=Rules.parcels(originX,originZ,legacy);
                // Never overwrite the old schema without keeping a copy.
                Path backup=path.resolveSibling("ledger-v1-backup.yml");
                if(!Files.exists(backup)) Files.copy(path,backup);
            } else {
                List<Rules.Plot> loaded=new ArrayList<>();
                ConfigurationSection ps=yaml.getConfigurationSection("plots");
                if(ps==null) throw new IOException("Missing parcel geometry");
                for(String id:ps.getKeys(false)) {
                    String k="plots."+id+".";
                    loaded.add(new Rules.Plot(id,yaml.getInt(k+"x"),yaml.getInt(k+"z"),yaml.getInt(k+"width"),yaml.getInt(k+"depth")));
                }
                if(yaml.getInt("schema")==2){
                    List<Rules.Plot> retained=loaded.stream().filter(p->owners.containsKey(p.id())).toList();
                    if(retained.size()>20)throw new IOException("More than twenty deeds exist; migration requires teacher review.");
                    // Retain all purchased parcels plus the nearest existing unowned lots.
                    List<Rules.Plot> selected=new ArrayList<>(retained);
                    loaded.stream().filter(p->!owners.containsKey(p.id())).sorted(Comparator.comparingLong(p->(long)p.x()*p.x()+(long)p.z()*p.z())).limit(20-retained.size()).forEach(selected::add);
                    plots=selected.size()==20?List.copyOf(selected):Rules.parcels(originX,originZ,selected);
                    loaded.stream().filter(p->!plots.contains(p)).forEach(retired::add);
                    Path backup=path.resolveSibling("ledger-v2-backup.yml");
                    if(!Files.exists(backup))Files.copy(path,backup);
                }else plots=List.copyOf(loaded);
            }
            ConfigurationSection old=yaml.getConfigurationSection("retired");
            if(old!=null)for(String id:old.getKeys(false)){
                String k="retired."+id+".";
                retired.add(new Rules.Plot(id,yaml.getInt(k+"x"),yaml.getInt(k+"z"),yaml.getInt(k+"width"),yaml.getInt(k+"depth")));
            }
            Set<String> ids=new HashSet<>(); Rules.Plot commons=new Rules.Plot("town",originX,originZ,25,25);
            if(!commons.inside())throw new IOException("Town outside settlement");
            for(Rules.Plot p:plots) {
                if(!p.inside() || p.intersects(commons) || !ids.add(p.id())) throw new IOException("Invalid parcel geometry");
            }
            for(int i=0;i<plots.size();i++) for(int j=i+1;j<plots.size();j++)
                if(plots.get(i).intersects(plots.get(j))) throw new IOException("Overlapping parcels");
            if(!ids.containsAll(owners.keySet()) || !accounts.keySet().containsAll(owners.values())) throw new IOException("Invalid plot ownership");
            if(yaml.getInt("schema")!=3) save();
        } else {
            originX=0; originZ=0; plots=Rules.parcels(0,0,List.of()); save();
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
    static final long EXIT_FEE=500;
    enum JobResult { CHANGED, UNCHANGED, SHORT }
    JobResult changeJob(UUID id,Job next,long day) throws IOException {
        Job old=jobs.get(id);
        if(old==next)return JobResult.UNCHANGED;
        Rules.Account prior=Objects.requireNonNull(accounts.get(id));
        long fee=old==null?0:EXIT_FEE;
        if(prior.cents()<fee)return JobResult.SHORT;
        String reason=old==null?"Joined "+next:"Left "+old+" (-"+Rules.money(fee)+")";
        if(next==null)jobs.remove(id);else jobs.put(id,next);
        try{
            // commit restores the wallet if the atomic ledger replacement fails.
            commit(id,prior.atDay(day).change(-fee,reason),null);
            return JobResult.CHANGED;
        }catch(IOException|RuntimeException ex){
            if(old==null)jobs.remove(id);else jobs.put(id,old);
            throw ex;
        }
    }
    private void save() throws IOException {
        long version=++revision;
        var wallets=Map.copyOf(accounts);
        var titles=Map.copyOf(jobs);
        var deeds=Map.copyOf(owners);
        var players=Map.copyOf(names);
        var old=List.copyOf(retired);
        SaveQueue.Write write=()->{
            persist(wallets,titles,deeds,players,old);
            saved=version;
        };
        if(queue==null)write.run();else queue.submit(path,write);
    }
    private void persist(Map<UUID,Rules.Account> accounts,Map<UUID,Job> jobs,Map<String,UUID> owners,
                         Map<UUID,String> names,List<Rules.Plot> retired)throws IOException {
        YamlConfiguration yaml=new YamlConfiguration();
        yaml.set("schema",3); jobs.forEach((id,job)->yaml.set("jobs."+id,job.name())); yaml.set("origin.x",originX); yaml.set("origin.z",originZ);
        for(Rules.Plot p:plots) {
            String k="plots."+p.id()+".";
            yaml.set(k+"x",p.x()); yaml.set(k+"z",p.z()); yaml.set(k+"width",p.width()); yaml.set(k+"depth",p.depth());
        }
        for(Rules.Plot p:retired){
            String k="retired."+p.id()+".";
            yaml.set(k+"x",p.x());yaml.set(k+"z",p.z());yaml.set(k+"width",p.width());yaml.set(k+"depth",p.depth());
        }
        for(var entry:accounts.entrySet()) {
            String k="accounts."+entry.getKey()+".";
            Rules.Account a=entry.getValue();
            yaml.set(k+"name",names.get(entry.getKey()));
            yaml.set(k+"cents",a.cents()); yaml.set(k+"day",a.day()); yaml.set(k+"placed",a.placed());
            yaml.set(k+"hunted",a.hunted().stream().map(UUID::toString).sorted().toList());
            yaml.set(k+"last",a.last()); yaml.set(k+"lumber",a.lumber());
        }
        owners.forEach((k,v)->yaml.set("owners."+k,v.toString()));
        Path temp=Files.createTempFile(path.getParent(),"ledger-", ".tmp");
        try {
            Files.writeString(temp,yaml.saveToString());
            Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temp); }
    }
}
