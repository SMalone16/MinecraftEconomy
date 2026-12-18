package org.pawling.economy;

import java.util.*;
import java.io.IOException;
import java.nio.file.*;

/** An owner has one file, regardless of how many property doors point to it.
 * Only immutable copies cross the writer boundary. */
final class CollectionBook {
    record Pet(UUID tag,String species,double hp,boolean stored,int xp){
        Pet(UUID tag,String species,double hp,boolean stored){this(tag,species,hp,stored,0);}
        int level(){return Growth.level(xp);}
        Pet earn(int points){return new Pet(tag,species,hp,stored,Math.min(Growth.threshold(30),xp+points));}
        Pet heal(double newHP){return new Pet(tag,species,newHP,stored,xp);}
        Pet transfer(){return new Pet(tag,species,hp,!stored,xp);}
    }
    SaveQueue queue;
    private final Path dir;
    private final Map<String,FieldGuide> guide;
    private final Map<UUID,List<Pet>> byPlayer=new HashMap<>();
    CollectionBook(Path dir,Map<String,FieldGuide> guide)throws IOException{
        this.dir=Files.createDirectories(dir);this.guide=guide;
        try(var paths=Files.newDirectoryStream(dir,"*.party")){
            for(Path path:paths){
                UUID who=UUID.fromString(path.getFileName().toString().replace(".party",""));
                List<Pet> items=new ArrayList<>();
                for(String row:Files.readAllLines(path)){
                    String[] a=row.split(",");
                    if((a.length!=4 && a.length!=5) || !Set.of("true","false").contains(a[3]))throw new IOException("Invalid companion record "+who);
                    items.add(new Pet(UUID.fromString(a[0]),a[1],Double.parseDouble(a[2]),Boolean.parseBoolean(a[3]),a.length==5?Integer.parseInt(a[4]):0));
                }
                validate(items);
                byPlayer.put(who,List.copyOf(items));
            }
        }
    }
    List<Pet> get(UUID who){return byPlayer.getOrDefault(who,List.of());}
    long count(UUID who){return get(who).stream().filter(p->!p.stored).count();}
    private void validate(List<Pet> pets){
        int carried=0;
        Set<UUID> tags=new HashSet<>();
        Map<String,Integer> copies=new HashMap<>();
        for(Pet p:pets){
            var s=guide.get(p.species);
            if(p.xp<0 || p.xp>Growth.threshold(30) || !tags.add(p.tag) || s==null || !(p.hp>0 && p.hp<=s.hp()))throw new IllegalArgumentException("Invalid creature");
            if(p.stored){
                if(copies.merge(p.species,1,Integer::sum)>3)throw new IllegalArgumentException("Three of this form are already stored.");
            }else if(++carried>3)throw new IllegalArgumentException("Your party is full.");
        }
    }
    void change(UUID who,Pet before,Pet after)throws IOException{
        var list=new ArrayList<>(get(who));
        if(before!=null){
            int i=list.indexOf(before);
            if(i<0)throw new IllegalArgumentException("Party changed. Open it again.");
            if(after==null)list.remove(i);else list.set(i,after);
        }else list.add(Objects.requireNonNull(after));
        write(who,list);
    }
    void healParty(UUID who)throws IOException{
        write(who,get(who).stream().map(p->p.stored?p:p.heal(guide.get(p.species).hp())).toList());
    }
    private void write(UUID who,List<Pet> list)throws IOException{
        validate(list);
        var snapshot=List.copyOf(list);
        if(queue==null)persist(who,snapshot);else queue.submit(dir.resolve(who+".party"),()->persist(who,snapshot));
        byPlayer.put(who,snapshot);
    }
    private void persist(UUID who,List<Pet> list)throws IOException{
        Path tmp=Files.createTempFile(dir,"party-", ".tmp");
        try{
            Files.write(tmp,list.stream().map(p->p.tag+","+p.species+","+p.hp+","+p.stored+","+p.xp).toList());
            Files.move(tmp,dir.resolve(who+".party"),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);

        }finally{Files.deleteIfExists(tmp);}
    }
}
