package org.pawling.economy;

import java.nio.file.*;
import java.util.*;
import static org.pawling.economy.CollectionBook.Pet;

/** Also runs as a standalone check against the exact Paper server libraries. */
public final class SwampCheck {
    private static void require(boolean b,String message){if(!b)throw new AssertionError(message);}
    private static void reject(RunnableWithException r)throws Exception{
        try{r.run();throw new AssertionError("invalid mutation accepted");}
        catch(IllegalArgumentException expected){}
    }
    interface RunnableWithException{void run()throws Exception;}
    public static void main(String[] args)throws Exception{
        require(Growth.wild(0)==5 && Growth.wild(31.99)==5 && Growth.wild(32)==6 && Growth.wild(1200)==30,"distance");
        for(int lv=5;lv<=30;lv++){
            require(Growth.level(Growth.threshold(lv))==lv,"threshold "+lv);
            if(lv>5)require(Growth.level(Growth.threshold(lv)-1)==lv-1 && Growth.strength(lv)>Growth.strength(lv-1),"level "+lv);
        }
        require(Growth.odds(.25,true)==.5 && Growth.odds(.75,true)==1 && Growth.odds(.25,false)==.25,"drink");
        var guide=FieldGuide.load();
        require(guide.size()==60,"one form per nonzero card");
        var wet=EnumSet.noneOf(FieldGuide.Habitat.class);
        var dry=EnumSet.noneOf(FieldGuide.Habitat.class);
        for(int x=-360;x<=360;x+=2)for(int z=-360;z<=360;z+=2){
            var h=FieldGuide.habitat(x,z);
            (Valley.height(x,z,h)<63?wet:dry).add(h);
        }
        for(var s:guide.values()){
            require((s.aquatic()?wet:dry).contains(s.home()),"missing habitat for "+s.id());
            require(s.ratio(8,0)>0 && s.ratio(8,0)<=1,"fraction "+s.id());
            require(s.weight()>0 && s.scale()>.3 && s.group()>=1,"form "+s.id());
            for(int i=1;i<=4;i++){
                double full=s.chance(i,s.hp());
                if(s.tier()==0)require(full==FieldGuide.commonPercent(i)/100.0,"common "+s.id());
                else require(full<FieldGuide.commonPercent(i)/100.0,"rarity penalty");
                require(s.chance(i,0)==0 && s.chance(i,1)>=full && s.chance(i,1)<=1,"catch range");
                require(s.chance(i,s.hp()/2.)>full || full==1,"weaken");
            }
        }
        require(guide.get("hybird").weight()<guide.get("tigley").weight(),"power affects rarity");
        Path tmp=Files.createTempDirectory("swamp-check");
        UUID owner=UUID.randomUUID(),other=UUID.randomUUID();
        try{
            var book=new CollectionBook(tmp,guide);
            for(int i=0;i<6;i++)book.change(owner,null,new Pet(UUID.randomUUID(),"lily",20,i>=3));
            Pet first=book.get(owner).getFirst();
            reject(()->book.change(owner,null,new Pet(UUID.randomUUID(),"aby",12,false)));
            reject(()->book.change(owner,first,first.transfer()));
            reject(()->book.change(owner,first,first.heal(0)));
            reject(()->book.change(owner,first,first.heal(81)));
            reject(()->book.change(other,first,null));
            book.change(owner,first,first.heal(45));
            reject(()->book.change(owner,first,null));
            book.change(owner,first.heal(45),null);
            var copy=new CollectionBook(tmp,guide);
            require(copy.count(owner)==2 && copy.get(other).isEmpty(),"restart and identity");
            Pet stored=copy.get(owner).getLast();
            copy.change(owner,stored,stored.transfer());
            require(copy.count(owner)==3 && copy.get(owner).size()==5,"withdraw and permanent defeat");
            Pet fighter=copy.get(owner).getFirst();
            copy.change(owner,fighter,fighter.earn(Growth.threshold(12)));
            copy.healParty(owner);
            var restored=new CollectionBook(tmp,guide).get(owner);
            require(restored.getFirst().level()==12 && restored.getFirst().transfer().level()==12,"XP persistence");
            require(restored.getFirst().earn(3000).level()==30,"cap");
            require(restored.stream().allMatch(p->p.hp()==(p.stored()?20:80)),"only heal party");
            Files.writeString(tmp.resolve(owner+".party"),fighter.tag()+",lily,50.0,false");
            require(new CollectionBook(tmp,guide).get(owner).getFirst().level()==5,"legacy migration");
            System.out.println("60 forms, habitats, probabilities, transfers, persistence and permanent defeat passed");
        }finally{Files.deleteIfExists(tmp.resolve(owner+".party"));Files.deleteIfExists(tmp);}
    }
}
