package org.pawling.economy;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.pawling.economy.Swamp.Body;

/** Player discovery flags survive transfers and defeat. Only ownership permits access to live stats. */
final class Journal {
    final Swamp game;
    private final NamespacedKey boost;
    private final Map<String,NamespacedKey> keys=new LinkedHashMap<>();
    private final Map<UUID,Integer> next=new HashMap<>();
    Journal(Swamp game){
        this.game=game;
        boost=new NamespacedKey(game.plugin,"iced_until");
        for(String id:game.guide.keySet())keys.put(id,new NamespacedKey(game.plugin,"discovery_"+id));
    }
    int seconds(Player p){
        long until=p.getPersistentDataContainer().getOrDefault(boost,PersistentDataType.LONG,0L);
        return (int)Math.clamp((until-System.currentTimeMillis()+999)/1000,0,60);
    }
    void drink(Player p){
        p.getPersistentDataContainer().set(boost,PersistentDataType.LONG,System.currentTimeMillis()+60000L);
        p.playSound(p.getLocation(),Sound.ENTITY_GENERIC_DRINK,1,1);
        p.sendMessage("§bBlue raspberry ice • 2× catch chance for 60 seconds!");
        send(p,"!drink");
    }
    boolean seen(Player p,String id){return p.getPersistentDataContainer().has(keys.get(id));}
    void observe(Player p,String id,boolean caught){
        var data=p.getPersistentDataContainer();
        byte old=data.getOrDefault(keys.get(id),PersistentDataType.BYTE,(byte)0);
        if(old==0 || caught && old==1)data.set(keys.get(id),PersistentDataType.BYTE,(byte)(caught?2:1));
    }
    Body sight(Player p){
        var hit=game.world.rayTrace(p.getEyeLocation(),p.getEyeLocation().getDirection(),24,FluidCollisionMode.NEVER,true,.14,
            e->e!=p && e!=p.getVehicle() && e instanceof LivingEntity);
        Body b=hit==null || hit.getHitEntity()==null?null:game.bodies.get(hit.getHitEntity().getUniqueId());
        if(b!=null)observe(p,b.s.id(),false);
        return b;
    }
    void reward(Player owner,Body b,int opponent,boolean ko){
        if(b.level>=Growth.MAX || b.mob.isDead())return;
        var pet=game.find(b);
        if(pet==null)return;
        int points=Growth.reward(opponent,ko);
        var updated=pet.heal(b.mob.getHealth()).earn(points);
        if(!game.change(b.owner,pet,updated))return;
        if(updated.level()>b.level){
            b.level=updated.level();
            owner.sendMessage("§a"+b.s.name()+" reached level "+b.level+"!");
            game.world.spawnParticle(Particle.HAPPY_VILLAGER,b.mob.getEyeLocation(),15,.35,.3,.35);
            send(owner,"!level");
        }
    }
    void heal(Player p){
        var id=p.getUniqueId();
        if(game.locked.contains(id))return;
        Body b=game.out.get(id);
        if(b!=null)game.sync(b);
        if(game.locked.contains(id))return;
        if(game.book.get(id).stream().noneMatch(pet->!pet.stored() && pet.hp()<game.guide.get(pet.species()).hp())){
            p.sendMessage("No injured companions in your party.");return;
        }
        try{game.book.healParty(id);}
        catch(IOException ex){game.locked.add(id);game.plugin.getLogger().severe("Party save failed: "+ex);p.sendMessage("Healing unavailable.");return;}
        if(b!=null && !b.mob.isDead())b.mob.setHealth(b.s.hp());
        p.sendMessage("§aAll living companions in your party are fully healed.");
        send(p,"!heal");
        int i=0;
        for(float pitch:new float[]{.75f,1f,1.125f,1.5f,2f}){
            Bukkit.getScheduler().runTaskLater(game.plugin,()->{
                if(!p.isOnline() || !game.world.equals(p.getWorld()))return;
                p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_BELL,.65f,pitch);
                game.world.spawnParticle(Particle.HEART,p.getEyeLocation(),4,.65,.32,.65);
            },i++*4L);
        }
    }
    private void send(Player p,String text){
        p.sendPluginMessage(game.plugin,Swamp.CHANNEL,text.getBytes(StandardCharsets.UTF_8));
    }
    void command(Player p,byte[] data){
        UUID who=p.getUniqueId();
        if(game.locked.contains(who) || game.tick<next.getOrDefault(who,0))return;
        next.put(who,game.tick+2);
        Body active=game.out.get(who);
        if(active!=null){active.aim=0;game.sync(active);}
        if(data[0]!=6){
            if(data.length!=37)return;
            String tag=new String(data,1,36,StandardCharsets.US_ASCII);
            var pet=game.book.get(who).stream().filter(q->!q.stored() && q.tag().toString().equals(tag)).findFirst().orElse(null);
            if(pet==null)return;
            if(data[0]==7)game.call(p,pet);
            if(data[0]==8 && active!=null && active.tag.equals(pet.tag()) && active.s.mount())game.menus.mount(p,active);
            if(data[0]==9 || data[0]==10)game.menus.heal(p,pet,data[0]==9?30:80,false);
            if(data[0]<9)return;
        }
        StringBuilder text=new StringBuilder("!book");
        for(var pet:game.book.get(who)){
            observe(p,pet.species(),true);
            int lv=pet.level();
            text.append("\np|").append(pet.species()).append('|').append(pet.tag()).append('|').append((int)Math.ceil(pet.hp()))
                .append('|').append(lv).append('|').append(pet.xp()-Growth.threshold(lv)).append('|')
                .append(Growth.threshold(lv+1)-Growth.threshold(lv)).append('|').append(pet.stored()?2:
                    active!=null && active.tag.equals(pet.tag())?1:0);
        }
        keys.forEach((id,key)->{
            if(seen(p,id))text.append("\nd|").append(id).append('|').append(p.getPersistentDataContainer().get(key,PersistentDataType.BYTE));
        });
        send(p,text.toString());
    }
}
