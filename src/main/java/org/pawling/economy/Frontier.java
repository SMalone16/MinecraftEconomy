package org.pawling.economy;

import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

/** Region-specific hostile mobs and mortality. All Bukkit calls are on the main thread. */
final class Frontier implements Listener {
    private final JavaPlugin plugin;private final World world;
    private final NamespacedKey strength,launch;
    private final Random random=new Random();
    private Boolean previousPvp;
    Frontier(JavaPlugin p,World w){plugin=p;world=w;strength=new NamespacedKey(p,"mob_strength");launch=new NamespacedKey(p,"safe_launch");}
    boolean safe(Location l){return world.equals(l.getWorld()) && Rules.settlement(l.getBlockX(),l.getBlockZ());}
    private boolean relevant(Entity e){return world.equals(e.getWorld());}
    private boolean hostile(Entity e){return e instanceof Monster || e instanceof Slime || e instanceof Phantom || e instanceof Ghast;}
    private boolean spider(Entity e){return e.getType()==EntityType.SPIDER || e.getType()==EntityType.CAVE_SPIDER;}
    void start(){
        previousPvp=world.getGameRuleValue(GameRules.PVP);world.setGameRule(GameRules.PVP,true);
        Bukkit.getPluginManager().registerEvents(this,plugin);
        Bukkit.getScheduler().runTaskTimer(plugin,this::patrol,20L,40L);
    }
    void stop(){if(previousPvp!=null)world.setGameRule(GameRules.PVP,previousPvp);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void spawn(CreatureSpawnEvent e){
        if(!relevant(e.getEntity()) || !hostile(e.getEntity()))return;
        if(safe(e.getLocation()) && !spider(e.getEntity())){e.setCancelled(true);return;}
        scale(e.getEntity(),safe(e.getLocation())?0.25:2.0);
    }
    private void scale(LivingEntity e,double factor){
        AttributeInstance attr=e.getAttribute(Attribute.MAX_HEALTH);if(attr==null)return;
        Double old=e.getPersistentDataContainer().get(strength,PersistentDataType.DOUBLE);
        if(old!=null && old==factor)return;
        double before=attr.getBaseValue(), fraction=e.getHealth()/Math.max(1,attr.getValue());
        double original=before/(old==null?1:old);
        attr.setBaseValue(Math.max(1,original*factor));
        e.getPersistentDataContainer().set(strength,PersistentDataType.DOUBLE,factor);
        if(!e.isDead() && e.getHealth()>0)e.setHealth(Math.min(attr.getValue(),Math.max(0.1,attr.getValue()*fraction)));
    }
    @EventHandler(ignoreCancelled=true)
    public void launch(ProjectileLaunchEvent e){
        if(e.getEntity().getShooter() instanceof Player p && relevant(p))
            e.getEntity().getPersistentDataContainer().set(launch,PersistentDataType.BYTE,(byte)(safe(p.getLocation())?1:0));
    }
    boolean launchedInTown(Entity e){return e.getPersistentDataContainer().getOrDefault(launch,PersistentDataType.BYTE,(byte)0)==1;}
    private Entity source(Entity e){
        if(e instanceof Projectile p && p.getShooter() instanceof Entity shooter)return shooter;
        if(e instanceof TNTPrimed t && t.getSource()!=null)return t.getSource();
        if(e instanceof AreaEffectCloud cloud && cloud.getSource() instanceof Entity src)return src;
        return e;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void damage(EntityDamageByEntityEvent e){
        if(!relevant(e.getEntity()))return;
        Entity src=source(e.getDamager());
        if(e.getEntity() instanceof Player && (src instanceof Player || src instanceof Tameable t && t.getOwner()!=null)){
            if(safe(src.getLocation()) || safe(e.getEntity().getLocation()) || launchedInTown(e.getDamager()))e.setCancelled(true);
            return;
        }
        if(hostile(src)){
            if(e.getEntity() instanceof Player && (safe(src.getLocation()) || safe(e.getEntity().getLocation()))){e.setCancelled(true);return;}
            if(safe(e.getEntity().getLocation()) && !spider(src)){e.setCancelled(true);return;}
            e.setDamage(e.getDamage()*(safe(src.getLocation())?0.25:2));
        }
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void target(EntityTargetLivingEntityEvent e){
        if(!relevant(e.getEntity()) || !(e.getTarget() instanceof Player))return;
        if((hostile(e.getEntity()) || e.getEntity() instanceof IronGolem) &&
            (safe(e.getEntity().getLocation()) || safe(e.getTarget().getLocation())))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void splash(PotionSplashEvent e){
        Entity src=source(e.getEntity());
        if(!(src instanceof Player))return;
        for(LivingEntity victim:e.getAffectedEntities())if(victim instanceof Player && !victim.equals(src) &&
            (safe(src.getLocation()) || safe(victim.getLocation()) || launchedInTown(e.getEntity())))e.setIntensity(victim,0);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void cloud(AreaEffectCloudApplyEvent e){
        Entity src=source(e.getEntity());
        if(src instanceof Player)e.getAffectedEntities().removeIf(v->v instanceof Player && !v.equals(src) &&
            (safe(src.getLocation()) || safe(v.getLocation()) || safe(e.getEntity().getLocation())));
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void death(PlayerDeathEvent e){
        if(!relevant(e.getEntity()))return;
        boolean keep=safe(e.getEntity().getLocation());
        e.setKeepInventory(keep);
        if(keep){e.getDrops().clear();e.setKeepLevel(true);e.setDroppedExp(0);}
        else e.setKeepLevel(false);
    }
    private void patrol(){
        for(LivingEntity mob:world.getLivingEntities()){
            if(!hostile(mob))continue;
            if(safe(mob.getLocation()) && !spider(mob)){mob.remove();continue;}
            if(safe(mob.getLocation()) && mob instanceof Mob m && m.getTarget() instanceof Player)m.setTarget(null);
            scale(mob,safe(mob.getLocation())?0.25:2);
        }
        // Vanilla night spawns still occur. Supplement daylight in loaded chunks only,
        // with a cap per player; zombies/skeletons burn in daylight, so use creepers/spiders.
        if(world.getTime()>12000)return;
        for(Player p:world.getPlayers()){
            if(safe(p.getLocation()) || p.getGameMode()!=GameMode.SURVIVAL)continue;
            long nearby=p.getNearbyEntities(48,24,48).stream().filter(this::hostile).count();
            if(nearby>=5 || random.nextInt(3)!=0)continue;
            for(int tries=0;tries<6;tries++){
                int dx=random.nextInt(65)-32,dz=random.nextInt(65)-32;
                if(dx*dx+dz*dz<24*24)continue;
                int x=p.getLocation().getBlockX()+dx,z=p.getLocation().getBlockZ()+dz;
                if(Rules.settlement(x,z) || !world.isChunkLoaded(x>>4,z>>4))continue;
                BlockPos pos=surface(x,z);
                if(pos==null)continue;
                world.spawnEntity(new Location(world,x+0.5,pos.y,z+0.5),random.nextBoolean()?EntityType.CREEPER:EntityType.SPIDER);
                break;
            }
        }
    }
    private record BlockPos(int y){}
    private BlockPos surface(int x,int z){
        int y=world.getHighestBlockYAt(x,z,HeightMap.MOTION_BLOCKING_NO_LEAVES)+1;
        if(y+1>=world.getMaxHeight() || y<world.getMinHeight()+1)return null;
        if(!world.getBlockAt(x,y-1,z).getType().isSolid() || !world.getBlockAt(x,y,z).getType().isAir() || !world.getBlockAt(x,y+1,z).getType().isAir())return null;
        return new BlockPos(y);
    }
}
