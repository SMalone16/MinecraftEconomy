package org.pawling.economy;

import java.util.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.*;
import org.bukkit.util.Vector;
import net.kyori.adventure.text.Component;
import static org.pawling.economy.Swamp.*;
import static java.lang.Math.*;

final class Encounters implements Listener {
    final Swamp game;
    Encounters(Swamp game){this.game=game;}
    private Body body(Entity e){return game.bodies.get(e.getUniqueId());}
    void arm(Player p,Body b){
        if(b.next>game.tick){p.sendActionBar(Component.text("Recovering • "+((b.next-game.tick+19)/20)+"s"));return;}
        b.aim=game.tick+120;
        p.sendActionBar(Component.text("Aim "+move(b)+" • Click a target within 24 blocks"));
    }
    @EventHandler(priority=EventPriority.LOWEST) public void interact(PlayerInteractEntityEvent e){
        Body b=body(e.getRightClicked());Player p=e.getPlayer();
        if(b==null)return;
        e.setCancelled(true);
        if(e.getHand()!=EquipmentSlot.HAND)return;
        if(p.getUniqueId().equals(b.owner)){if(b.s.mount())game.menus.mount(p,b);else arm(p,b);}
        else if(b.wild())p.sendActionBar(Component.text(b.s.name()+" • Lv "+b.level+" • "+b.s.rarity()+" • "+(int)ceil(b.mob.getHealth())+"/"+b.s.hp()+" HP"));
    }
    static double incoming(boolean wild,double amount){return wild?amount*10:amount;}
    // Once per uncancelled damage event, including environmental and skill damage.
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void scaleDamage(EntityDamageEvent e){
        Body b=body(e.getEntity());
        if(b!=null && b.wild())e.setDamage(incoming(true,e.getDamage()));
    }
    @EventHandler(priority=EventPriority.LOWEST) public void hurt(EntityDamageEvent e){
        Body b=body(e.getEntity());if(b==null)return;
        if((b.s.flying() && e.getCause()==EntityDamageEvent.DamageCause.FALL) ||
            (b.s.aquatic() && e.getCause()==EntityDamageEvent.DamageCause.DROWNING)){
            e.setCancelled(true);return;
        }
        if(!(e instanceof EntityDamageByEntityEvent attack))return;
        Entity src=attack.getDamager();
        if(src instanceof Player p && p.getUniqueId().equals(b.owner)){e.setCancelled(true);arm(p,b);return;}
        if(src instanceof Projectile shot && shot.getShooter() instanceof Entity shooter)src=shooter;
        if(b.immune>game.tick || (!b.wild() && (town(b.pos()) || town(src.getLocation()) || src.getUniqueId().equals(b.owner)))){
            e.setCancelled(true);return;
        }
        if(src instanceof LivingEntity living && b.wild() && !e.isCancelled())alert(b,living);
    }
    void alert(Body b,LivingEntity source){b.enemy=source;b.alert=game.tick+140;}
    private boolean valid(Body b,LivingEntity victim){
        if(victim==null || !victim.isValid() || victim.isDead() || victim==b.mob || victim.isInvulnerable()
            || victim.getUniqueId().equals(b.owner) || !game.world.equals(victim.getWorld())
            || !(victim instanceof Mob || victim instanceof Player) || game.plugin.protectedMob(victim))return false;
        Body other=body(victim);
        boolean rival=victim instanceof Player || other!=null && !other.wild() || victim instanceof Tameable t && t.isTamed();
        if(victim instanceof Player p && p.getGameMode()!=GameMode.SURVIVAL && p.getGameMode()!=GameMode.ADVENTURE)return false;
        if(rival && (town(b.pos()) || town(victim.getLocation())))return false;
        if(other!=null && !other.wild()){
            Player rivalOwner=Bukkit.getPlayer(other.owner);
            if(rivalOwner==null || town(rivalOwner.getLocation()))return false;
        }
        if(!b.wild()){
            Player p=Bukkit.getPlayer(b.owner);
            if(p==null || !game.world.equals(p.getWorld()) || (rival && town(p.getLocation())))return false;
            if(victim instanceof Tameable t && p.equals(t.getOwner()))return false;
            if(!game.plugin.canTarget(p,victim))return false;
        }
        return true;
    }
    // A model hit is only a hint. Check the current server eye ray against
    // the scaled body with bounded motion tolerance and a separate wall test.
    void click(Player p,int action,int id){
        Body b=null;
        for(Body candidate:game.bodies.values())if(candidate.mob.getEntityId()==id){b=candidate;break;}
        Body mine=game.out.get(p.getUniqueId());
        if(action==2 && (mine==null || mine.aim<=game.tick))return;
        Location eye=p.getEyeLocation();
        double reach=action==2?24:p.getAttribute(org.bukkit.attribute.Attribute.ENTITY_INTERACTION_RANGE).getValue();
        if(b==null || !b.mob.isValid() || b.mob.isDead() || !b.mob.getWorld().equals(p.getWorld()))return;
        double tolerance=min(.45,max(0,p.getPing())*.0015);
        double margin=.35*b.s.scale()+tolerance;
        var box=b.mob.getBoundingBox().expand(margin,.52*b.s.scale()+tolerance,margin);
        var hit=box.rayTrace(eye.toVector(),eye.getDirection(),reach);
        if(!box.contains(eye.toVector()) && hit==null || !p.hasLineOfSight(b.mob)
            || eye.distanceSquared(b.mob.getEyeLocation())>pow(reach+b.s.scale()+tolerance,2)
            || hit!=null && game.world.rayTraceBlocks(eye,eye.getDirection(),hit.getHitPosition().distance(eye.toVector()),FluidCollisionMode.NEVER,true)!=null){
            p.sendActionBar(Component.text("Blocked or out of reach"));return;
        }
        game.journal.observe(p,b.s.id(),false);
        if(action==2){
            if(!valid(mine,b.mob)){p.sendActionBar(Component.text("Protected target • try a wild creature"));return;}
            mine.aim=0;alert(mine,b.mob);
            p.sendActionBar(Component.text(move(mine)+" → "+b.s.name()+" • closing in"));
        }else if(b==mine){
            if(action==13 && b.s.mount())game.menus.mount(p,b);else arm(p,b);
        }else if(action==12){
            double before=b.mob.getHealth();
            p.attack(b.mob);
            p.sendActionBar(Component.text(b.s.name()+(b.mob.getHealth()<before?" • Hit!":" • Blocked or recovering")));
        }
    }
    void target(Player p,Body b){
        b.aim=0;
        var hit=game.world.rayTrace(p.getEyeLocation(),p.getEyeLocation().getDirection(),24,FluidCollisionMode.NEVER,true,.3,
            e->e!=p && e!=b.mob && (e instanceof Mob || e instanceof Player));
        if(hit==null || !(hit.getHitEntity() instanceof LivingEntity target) || !valid(b,target) || !p.hasLineOfSight(target)){
            p.sendActionBar(Component.text("No clear target • PvP requires everyone in wilderness"));return;
        }
        alert(b,target);
        p.sendActionBar(Component.text(b.s.name()+" → "+target.getName()));
    }
    Location goal(Body b){
        if(b.stun>game.tick)return null;
        if(game.tick>b.alert || b.enemy==null || !b.enemy.isValid() || !game.world.equals(b.enemy.getWorld())
            || b.enemy.getLocation().distanceSquared(b.pos())>32*32)b.enemy=null;
        // Flight from a threat is allowed even where retaliation is prohibited.
        if(b.enemy!=null && !valid(b,b.enemy) && !(b.wild() && b.s.mood().equals("shy")))b.enemy=null;
        if(b.wild() && b.enemy==null && b.s.mood().equals("hunt") && game.tick>=b.nextHunt && !town(b.pos())){
            b.nextHunt=game.tick+20;
            b.enemy=b.mob.getNearbyEntities(11,6,11).stream().filter(e->e instanceof Player || body(e)!=null && body(e).s!=b.s)
                .map(e->(LivingEntity)e).filter(e->valid(b,e) && b.mob.hasLineOfSight(e))
                .min(Comparator.comparingDouble(e->b.pos().distanceSquared(e.getLocation()))).orElse(null);
            b.alert=game.tick+100;
        }
        LivingEntity victim=b.enemy;if(victim==null)return null;
        if(b.s.mood().equals("shy") && b.wild()){
            Vector escape=b.pos().toVector().subtract(victim.getLocation().toVector()).setY(0);
            if(escape.lengthSquared()>.001)return b.pos().add(escape.normalize().multiply(6));
            return null;
        }
        int range=range(move(b));
        if(b.pos().distanceSquared(victim.getLocation())<=range*range && b.mob.hasLineOfSight(victim)){
            if(game.tick>=b.next){
                strike(b,victim);
                if(!b.wild())b.enemy=null;
            }
            return null;
        }
        if(game.tick+5>=b.alert && !b.wild()){
            Player p=Bukkit.getPlayer(b.owner);
            if(p!=null)p.sendActionBar(Component.text("Target out of reach"));
        }
        return victim.getLocation();
    }
    static int range(String move){
        return switch(move){
            case "Energy Peck","Tide Pulse","Water Shuriken","Flood Surge","Stone Surge","Strawberry Spray",
                 "Bone Hurl","Berry Blast","Energy Spore","Root Energy","Poison Cannon","Sunbeam","Golden Flare",
                 "Shield Spore","Golden Pulse","Electric Flash","Fire Blast","Skimmer Surge","Healing Charm"->14;
            default->4;
        };
    }
    String move(Body b){return b.hits%3==2?b.s.charged():b.s.move();}
    static void status(LivingEntity e,PotionEffectType type,int ticks,int level){
        e.addPotionEffect(new PotionEffect(type,ticks,level,false,true));
    }
    private void heal(Body b,double n){if(!b.mob.isDead())b.mob.setHealth(min(b.s.hp(),b.mob.getHealth()+n));}
    private void strike(Body b,LivingEntity target){
        FieldGuide s=b.s;Body other=body(target);
        boolean charged=b.hits%3==2;
        String effect=charged?s.bonus():s.effect(),name=move(b);
        double hp=target.getHealth(),full=target.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
        double fraction=s.ratio(1+(int)b.mob.getNearbyEntities(8,6,8).stream().filter(game::known).count(),b.hits/3);
        double damage=charged?min(90,full*fraction):s.power();
        if(effect.equals("execute") && other!=null && hp<full*.5)damage=hp;
        if(effect.equals("finish") && hp<=full*.5)damage*=1.5;
        if(effect.equals("haunt") && hp==full && other!=null)damage=hp*8/9;
        if(effect.equals("desperate") && b.mob.getHealth()<30)damage*=1.6;
        if(effect.equals("swarm"))damage+=min(40,4*b.mob.getNearbyEntities(6,4,6).stream().filter(game::known).count());
        if(other==null)damage=charged?min(8,full*fraction*.65):min(8,damage/8);
        damage*=Growth.strength(b.level);
        b.next=game.tick+max(28,72-s.pace()/2);b.hits++;b.attackAt=game.tick;
        Vector ray=target.getEyeLocation().toVector().subtract(b.mob.getEyeLocation().toVector());
        if(ray.lengthSquared()<.001)ray=new Vector(0,0,1);
        Vector dir=ray.clone().normalize();game.face(b,dir);
        var dust=new Particle.DustOptions(Color.fromRGB(Integer.parseInt(s.colors().split(" ")[charged?2:1],16)),charged?1.35f:.9f);
        for(double d=0;d<ray.length();d+=.45)
            game.world.spawnParticle(Particle.DUST,b.mob.getEyeLocation().add(dir.clone().multiply(d)),1,0,0,0,0,dust);
        game.world.playSound(target.getLocation(),charged?Sound.BLOCK_AMETHYST_BLOCK_CHIME:Sound.ENTITY_PLAYER_ATTACK_SWEEP,.6f,1.25f);
        Player owner=b.wild()?null:Bukkit.getPlayer(b.owner);
        String announcement=s.name()+" Lv "+b.level+" • "+name+" → "+target.getName();
        if(owner!=null)owner.sendActionBar(Component.text(announcement));
        if(target instanceof Player hit)hit.sendActionBar(Component.text(announcement));
        if(damage>0){
            // Attribute commanded damage to its trainer so hunting limits and land protections still apply.
            target.damage(damage,owner==null?b.mob:owner);
            if(target.getHealth()>=hp){if(owner!=null)owner.sendActionBar(Component.text(name+" • blocked or recovering"));return;}
            if(other!=null && other.wild() && owner!=null)alert(other,b.mob);
        }
        if(owner!=null && (other!=null || target instanceof Monster || target instanceof Player))
            game.journal.reward(owner,b,other==null?5:other.level,target.isDead());
        if(effect.equals("drain") || effect.equals("rest"))heal(b,hp-target.getHealth());
        if(effect.equals("rest"))b.next+=50;
        if(target.isDead())return;
        switch(effect){
            case "pull"->target.setVelocity(dir.multiply(-.8).setY(.19));
            case "gust","push","crush"->target.setVelocity(dir.multiply(effect.equals("gust")?1.1:.65).setY(.31));
            case "leap"->b.mob.setVelocity(dir.multiply(.48).setY(.32));
            case "heal"->heal(b,s.hp()*.25);
            case "guard"->b.immune=game.tick+45;
            case "haste"->b.next-=20;
            case "expose"->{status(target,PotionEffectType.WEAKNESS,90,1);b.next-=25;}
            case "blind"->{status(target,PotionEffectType.BLINDNESS,36,0);status(target,PotionEffectType.SLOWNESS,36,1);}
            case "sicken","rend","sting","venom"->status(target,effect.equals("venom")?PotionEffectType.POISON:PotionEffectType.WEAKNESS,60,0);
            case "burn"->target.setFireTicks(45);
            case "repel"->{target.setVelocity(dir.multiply(1.15).setY(.24));if(other!=null)other.enemy=null;}
            case "slow","bind","tighten","stun"->{
                status(target,PotionEffectType.SLOWNESS,45,effect.equals("slow")?1:4);
                if(other!=null)other.stun=game.tick+30;
            }
            default->{} // Damage or healing modifiers were applied above.
        }
    }
}
