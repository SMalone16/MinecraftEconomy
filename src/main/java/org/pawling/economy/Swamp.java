package org.pawling.economy;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.util.Vector;
import org.bukkit.potion.*;
import net.kyori.adventure.text.Component;
import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import static java.lang.Math.*;
import static org.pawling.economy.CollectionBook.Pet;

/** A live body is a temporary projection of a party slot. Never persist it to the world. */
final class Swamp implements Listener,PluginMessageListener {
    static final String CHANNEL="pawling:swamp";
    final EconomyPlugin plugin;
    final World world;
    final Ledger ledger;
    final Map<String,FieldGuide> guide;
    final CollectionBook book;
    final NamespacedKey ball,tonic;
    final Random random=new Random();
    final Map<UUID,Body> bodies=new HashMap<>(),out=new HashMap<>();
    final Set<UUID> locked=new HashSet<>();
    final Map<UUID,Integer> rest=new HashMap<>();
    final Sanctuary menus;
    final Journal journal;
    final ItemStack[] balls=new ItemStack[4];
    final Encounters fights;
    int tick;
    Railway railway;
    final Map<UUID,Integer> lastClick=new HashMap<>();
    final LinkedHashMap<Body,Location> paths=new LinkedHashMap<>();
    int pathPeak,pathCount,cycle;
    long frameBytes;
    // Reliable ordered channel. Unchanged bodies need no repeated name, move
    // or health. Full frames every three seconds recover a restarted renderer.
    private final Map<UUID,Map<Integer,String>> sent=new HashMap<>();
    String metrics(){return "bodies="+bodies.size()+" paths="+pathCount+" peak/tick="+pathPeak+" queued="+paths.size()+" frame bytes="+frameBytes;}
    static boolean due(int tick,int seed,int period){return Math.floorMod(tick-seed,period)==0;}
    static final class Body {
        final Pig mob;
        final FieldGuide s;
        final UUID owner,tag;
        LivingEntity enemy;
        int level,next,hits,immune,stun,aim,steer,lastInput,alert,attackAt=-100;
        Vector heading;
        Location wander,previousGoal,lastPoint;
        int phase,nextPath,nextHunt,stuck;
        boolean near=true;
        Body(Pig mob,FieldGuide s,UUID owner,UUID tag){
            this.mob=mob;this.s=s;this.owner=owner;this.tag=tag;
        }
        boolean wild(){return owner==null;}
        boolean ridden(){return !mob.getPassengers().isEmpty();}
        Location pos(){return mob.getLocation();}
    }
    Swamp(EconomyPlugin plugin,World world,Ledger ledger)throws IOException{
        this.plugin=plugin;this.world=world;this.ledger=ledger;
        guide=FieldGuide.load();
        book=new CollectionBook(plugin.getDataFolder().toPath().resolve("companions"),guide);
        ball=new NamespacedKey(plugin,"element_ball");tonic=new NamespacedKey(plugin,"tonic");
        menus=new Sanctuary(this);journal=new Journal(this);fights=new Encounters(this);
    }
    void start(){
        for(Listener l:List.of(this,menus,fights))Bukkit.getPluginManager().registerEvents(l,plugin);
        Bukkit.getMessenger().registerIncomingPluginChannel(plugin,CHANNEL,this);
        Bukkit.getMessenger().registerOutgoingPluginChannel(plugin,CHANNEL);
        String[] names={"Copper","Iron","Gold","Diamond"};
        Material[] materials={Material.COPPER_INGOT,Material.IRON_INGOT,Material.GOLD_INGOT,Material.DIAMOND};
        for(int i=0;i<4;i++){
            ItemStack item=plugin.item(Material.SNOWBALL,"§b"+names[i]+" Ball",List.of("§fThrow at a wild creature",FieldGuide.commonPercent(i+1)+"% • full-health common","Weaken it first for better odds."));
            int tier=i+1;
            item.editMeta(m->m.getPersistentDataContainer().set(ball,PersistentDataType.INTEGER,tier));
            balls[i]=item;
            NamespacedKey key=new NamespacedKey(plugin,"ball_"+tier);
            Bukkit.removeRecipe(key);
            Bukkit.addRecipe(new ShapelessRecipe(key,item).addIngredient(materials[i]).addIngredient(Material.REDSTONE));
        }
        for(Rules.Plot plot:ledger.plots)if(ledger.owners.containsKey(plot.id()))menus.furnish(plot);
        Bukkit.getScheduler().runTaskTimer(plugin,this::step,1,1);
        plugin.getLogger().info("Great Swamp • "+guide.size()+" forms • "+world.getGenerator());
    }
    void stop(){for(Body b:List.copyOf(bodies.values()))remove(b,true);}
    static boolean town(Location l){return Rules.settlement(l.getBlockX(),l.getBlockZ());}
    boolean known(Entity e){return bodies.containsKey(e.getUniqueId());}
    Pet find(Body b){return book.get(b.owner).stream().filter(p->p.tag().equals(b.tag)).findFirst().orElse(null);}
    boolean change(UUID who,Pet before,Pet after){
        Player p=Bukkit.getPlayer(who);
        if(locked.contains(who)){if(p!=null)p.sendMessage("§cCollection locked. Tell the teacher.");return false;}
        try{book.change(who,before,after);return true;}
        catch(IllegalArgumentException ex){if(p!=null)p.sendMessage(ex.getMessage());}
        catch(IOException ex){
            locked.add(who);
            plugin.getLogger().log(java.util.logging.Level.SEVERE,"Collection write failed for "+who,ex);
            if(p!=null)p.sendMessage("§cCollection locked. Tell the teacher.");
        }
        return false;
    }
    void sync(Body b){
        if(b.wild())return;
        Pet pet=find(b);
        if(pet!=null && b.mob.getHealth()!=pet.hp())change(b.owner,pet,b.mob.getHealth()<=0?null:pet.heal(b.mob.getHealth()));
    }
    void remove(Body b,boolean save){
        if(!bodies.remove(b.mob.getUniqueId(),b))return;
        if(!b.wild()){
            if(save)sync(b);
            out.remove(b.owner,b);
            rest.put(b.owner,max(tick+10,b.next));
        }
        paths.remove(b);
        b.mob.eject();b.mob.remove();
    }
    @EventHandler public void quit(PlayerQuitEvent e){sent.remove(e.getPlayer().getUniqueId());lastClick.remove(e.getPlayer().getUniqueId());recall(e.getPlayer());}
    @EventHandler public void died(PlayerDeathEvent e){recall(e.getPlayer());}
    @EventHandler public void changed(PlayerChangedWorldEvent e){sent.remove(e.getPlayer().getUniqueId());recall(e.getPlayer());}
    void recall(Player p){Body b=out.get(p.getUniqueId());if(b!=null)remove(b,true);}
    @EventHandler public void join(PlayerJoinEvent e){
        Player p=e.getPlayer();
        p.sendMessage("§aGreat Swamp §f• P or /creatures • Craft a metal ingot or diamond with redstone dust. Throw to catch!");
        for(Pet pet:book.get(p.getUniqueId()))journal.observe(p,pet.species(),true);
        for(int i=1;i<=4;i++)p.discoverRecipe(new NamespacedKey(plugin,"ball_"+i));
    }
    @EventHandler(ignoreCancelled=true) public void launch(PlayerLaunchProjectileEvent e){
        if(!world.equals(e.getPlayer().getWorld()) || !(e.getProjectile() instanceof Snowball snow))return;
        Integer tier=e.getItemStack().getPersistentDataContainer().get(ball,PersistentDataType.INTEGER);
        if(tier==null)return;
        Player p=e.getPlayer();
        if(book.count(p.getUniqueId())>=3 || locked.contains(p.getUniqueId())){
            e.setCancelled(true);e.setShouldConsume(false);p.sendMessage("Make space at your property chest first.");return;
        }
        snow.getPersistentDataContainer().set(ball,PersistentDataType.INTEGER,tier);
    }
    @EventHandler(ignoreCancelled=true) public void impact(ProjectileHitEvent e){
        if(!(e.getEntity() instanceof Snowball snow) || !(snow.getShooter() instanceof Player p))return;
        Integer tier=snow.getPersistentDataContainer().get(ball,PersistentDataType.INTEGER);
        if(tier==null)return;
        e.setCancelled(true);snow.remove();
        Body b=e.getHitEntity()==null?null:bodies.get(e.getHitEntity().getUniqueId());
        if(b==null || !b.wild() || !b.mob.isValid() || b.mob.isDead() || b.mob.getHealth()<=0){p.sendActionBar(Component.text("Aim at a living wild creature."));return;}
        UUID id=p.getUniqueId();
        if(!p.isOnline() || !world.equals(p.getWorld()) || book.count(id)>=3)return;
        double chance=Growth.odds(b.s.chance(tier,b.mob.getHealth()),journal.seconds(p)>0);
        if(random.nextDouble()>=chance){
            p.sendActionBar(Component.text(b.s.name()+" escaped • "+round(chance*100)+"% chance"));
            world.spawnParticle(Particle.CLOUD,b.mob.getEyeLocation(),9,.25,.25,.25,.03);
            fights.alert(b,p);return;
        }
        if(!change(id,null,new Pet(UUID.randomUUID(),b.s.id(),b.mob.getHealth(),false,Growth.threshold(b.level))))return;
        journal.observe(p,b.s.id(),true);
        world.spawnParticle(Particle.HAPPY_VILLAGER,b.mob.getEyeLocation(),18,.3,.4,.3);
        p.playSound(p.getLocation(),Sound.ENTITY_PLAYER_LEVELUP,.6f,1.6f);
        remove(b,false);
        p.sendMessage("§aCaught "+b.s.name()+"! §fP • "+book.count(id)+"/3");
    }
    @EventHandler(ignoreCancelled=true) public void transform(EntityTransformEvent e){if(known(e.getEntity()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void regain(EntityRegainHealthEvent e){if(known(e.getEntity()))e.setCancelled(true);}
    @EventHandler(ignoreCancelled=true) public void leash(PlayerLeashEntityEvent e){if(known(e.getEntity()))e.setCancelled(true);}
    @EventHandler public void death(EntityDeathEvent e){
        Body b=bodies.remove(e.getEntity().getUniqueId());
        if(b==null)return;
        paths.remove(b);
        if(!b.wild()){
            Pet pet=find(b);
            if(pet!=null)change(b.owner,pet,null);
            out.remove(b.owner,b);
            Player owner=Bukkit.getPlayer(b.owner);
            if(owner!=null)owner.sendMessage("§c"+b.s.name()+" was defeated permanently.");
        }
        e.getDrops().clear();e.setDroppedExp(0);
        Material meat=b.s.aquatic()?Material.SALMON:b.s.flying()?Material.CHICKEN:
            switch(b.s.rig()){case "rabbit","frog","squirrel","bug","crawler"->Material.RABBIT;case "deer","bear"->Material.BEEF;default->Material.PORKCHOP;};
        e.getDrops().add(new ItemStack(meat));
    }
    Body create(FieldGuide s,Location l,UUID owner,Pet pet){
        Pig pig=world.spawn(l,Pig.class,m->{
            m.setPersistent(false);m.setRemoveWhenFarAway(false);m.setSilent(true);m.setBreed(false);
            m.setAgeLock(true);m.setLootTable(null);
            m.getAttribute(Attribute.MAX_HEALTH).setBaseValue(s.hp());m.setHealth(pet==null?s.hp():pet.hp());
            m.getAttribute(Attribute.SCALE).setBaseValue(s.scale());
            m.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(s.pace()/115.0);
            m.setGravity(!s.flying());m.setCanPickupItems(false);
            m.customName(Component.text(s.name()));m.setCustomNameVisible(false);
        });
        Bukkit.getMobGoals().removeAllGoals(pig);
        Body b=new Body(pig,s,owner,pet==null?null:pet.tag());
        b.phase=cycle++;
        b.level=pet==null?Growth.wild(Math.hypot(l.getX()-world.getSpawnLocation().getX(),l.getZ()-world.getSpawnLocation().getZ())):pet.level();
        bodies.put(pig.getUniqueId(),b);
        if(owner!=null){out.put(owner,b);b.next=rest.getOrDefault(owner,0);}
        return b;
    }
    private boolean loaded(org.bukkit.util.BoundingBox box){
        if(box.getMinY()<world.getMinHeight() || box.getMaxY()>world.getMaxHeight())return false;
        int x1=Location.locToBlock(box.getMinX())>>4,x2=Location.locToBlock(box.getMaxX())>>4;
        int z1=Location.locToBlock(box.getMinZ())>>4,z2=Location.locToBlock(box.getMaxZ())>>4;
        for(int x=x1;x<=x2;x++)for(int z=z1;z<=z2;z++)if(!world.isChunkLoaded(x,z))return false;
        return true;
    }
    boolean roomToRide(Body b){
        Location l=b.pos();
        var box=CreatureSpace.bounds(l.getX(),l.getY(),l.getZ(),b.s.scale(),true);
        return loaded(box) && !b.mob.wouldCollideUsing(box);
    }
    boolean clear(Location l,FieldGuide s){
        var box=CreatureSpace.bounds(l.getX(),l.getY(),l.getZ(),s.scale(),false);
        return loaded(box) && !world.hasCollisionsIn(box);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void movement(io.papermc.paper.event.entity.EntityMoveEvent e){
        Body b=bodies.get(e.getEntity().getUniqueId());
        if(b==null || !e.hasChangedPosition())return;
        Location a=e.getFrom(),z=e.getTo();
        var box=CreatureSpace.bounds(a.getX(),a.getY(),a.getZ(),b.s.scale(),b.ridden());
        double dx=z.getX()-a.getX(),dy=z.getY()-a.getY(),dz=z.getZ()-a.getZ();
        if(CreatureSpace.clear(box,dx,dy,dz,q->loaded(q) && !b.mob.wouldCollideUsing(q)))return;
        // Permit escape from a block placed around an existing creature.
        if(loaded(box) && b.mob.wouldCollideUsing(box) && dx*dx+dy*dy+dz*dz<.25
            && loaded(box.shift(dx,dy,dz)) && !b.mob.wouldCollideUsing(box))return;
        e.setCancelled(true);
        cancelPath(b);
        b.wander=null;
        Vector velocity=b.mob.getVelocity();
        // Allow a grounded walker to jump up the next step instead of
        // repeatedly pushing into a stair. Airborne forms brake at ceilings.
        double lift=0;
        if(!b.s.aquatic() && (abs(dx)+abs(dz)>.001) && (b.s.flying() || b.mob.isOnGround())){
            var above=CreatureSpace.bounds(a.getX(),a.getY()+.5,a.getZ(),b.s.scale(),b.ridden());
            if(loaded(above) && !b.mob.wouldCollideUsing(above))lift=b.s.flying()?.24:.42;
        }
        b.mob.setVelocity(velocity.zero().setY(lift));
    }
    Location landing(Player p,FieldGuide s){
        for(int r=1;r<=4;r++)for(int i=0;i<12;i++){
            double angle=i*PI/6+toRadians(p.getYaw());
            Location q=p.getLocation().add(-sin(angle)*r,0,cos(angle)*r);
            if(!clear(q,s) || world.rayTraceBlocks(p.getEyeLocation(),
                q.clone().add(0,.45*s.scale(),0).subtract(p.getEyeLocation()).toVector(),
                p.getEyeLocation().distance(q.clone().add(0,.45*s.scale(),0)),FluidCollisionMode.NEVER,true)!=null)continue;
            if(s.aquatic() && !water(q) && !water(q.clone().add(0,-1,0)))continue;
            if(!s.flying() && !s.aquatic() && !q.clone().add(0,-1,0).getBlock().getType().isSolid())continue;
            return q;
        }
        return null;
    }
    void call(Player p,Pet pet){
        UUID id=p.getUniqueId();
        Body active=out.get(id);
        if(active!=null && active.tag.equals(pet.tag())){recall(p);return;}
        FieldGuide s=guide.get(pet.species());
        Location spot=landing(p,s);
        if(spot==null){p.sendMessage(s.aquatic()?"Stand at the water's edge first.":"Find clear ground first.");return;}
        recall(p);create(s,spot,id,pet);
        p.sendMessage("§a"+s.name()+" §f• Click to aim "+s.move()+(s.mount()?" • Right-click to ride":""));
    }
    static boolean water(Location l){return l.getBlock().getType()==Material.WATER;}
    void populate(Player p){
        if(bodies.size()>=96 || p.getLocation().getY()<52)return;
        long nearby=bodies.values().stream().filter(b->b.wild() && b.pos().distanceSquared(p.getLocation())<2304).count();
        if(nearby>=8)return;
        for(int n=0;n<8;n++){
            double a=random.nextDouble()*2*PI,r=random.nextDouble()*23+13;
            int x=p.getLocation().getBlockX()+(int)(r*cos(a)),z=p.getLocation().getBlockZ()+(int)(r*sin(a));
            if(!allowed(x,z))continue;
            var habitat=FieldGuide.habitat(x,z);
            boolean wet=surface(x,z).getType()==Material.WATER;
            List<FieldGuide> pool=guide.values().stream().filter(s->s.home()==habitat && (s.flying() || s.aquatic()==wet)).toList();
            if(pool.isEmpty())continue;
            double roll=random.nextDouble()*pool.stream().mapToDouble(FieldGuide::weight).sum();
            FieldGuide chosen=pool.getLast();
            for(FieldGuide s:pool)if((roll-=s.weight())<=0){chosen=s;break;}
            // Avoid making a rare form guaranteed even in a small specialized habitat.
            if(random.nextDouble()>new double[]{1,.83,.55,.22}[chosen.tier()])return;
            int size=chosen.group()==1?1:2+random.nextInt(chosen.group()-1);
            int made=0;
            for(int attempt=0;attempt<12 && made<size && bodies.size()<96 && made+nearby<10;attempt++){
                int xx=x+(attempt==0?0:random.nextInt(9)-4),zz=z+(attempt==0?0:random.nextInt(9)-4);
                if(!allowed(xx,zz) || FieldGuide.habitat(xx,zz)!=habitat)continue;
                Block floor=surface(xx,zz);
                boolean liquid=floor.getType()==Material.WATER;
                if(!chosen.flying() && liquid!=chosen.aquatic())continue;
                if(!liquid && !floor.getType().isSolid() || Tag.LOGS.isTagged(floor.getType()))continue;
                Location l=floor.getLocation().add(.5,chosen.flying()?3:liquid?.65:1,.5);
                if(!clear(l,chosen) || !world.getNearbyEntities(l,1,1,1).isEmpty())continue;
                create(chosen,l,null,null);made++;
            }
            if(made>0)return;
        }
    }
    boolean allowed(int x,int z){
        return !Landscape.platform(x,z) && world.isChunkLoaded(x>>4,z>>4) && !plugin.hub(new Location(world,x,64,z)) && ledger.plots.stream().noneMatch(q->q.contains(x,z));
    }
    Block surface(int x,int z){return world.getHighestBlockAt(x,z,HeightMap.MOTION_BLOCKING_NO_LEAVES);}
    void step(){
        tick++;
        List<Player> players=world.getPlayers();
        for(Player p:players)if(due(tick,p.getEntityId(),60))populate(p);
        for(Body b:List.copyOf(bodies.values())){
            if(!bodies.containsKey(b.mob.getUniqueId()))continue;
            if(!b.mob.isValid()){remove(b,true);continue;}
            boolean update=due(tick,b.phase,5);
            if(!b.wild() && update)sync(b);
            if(b.wild() && due(tick,b.phase,20)){
                double distance=Double.MAX_VALUE;
                Location l=b.pos();
                for(Player p:players)distance=min(distance,p.getLocation().distanceSquared(l));
                if(distance>=6400 && due(tick,b.phase,100)){remove(b,false);continue;}
                b.near=distance<40*40;
            }
            if(b.ridden()){
                ride(b);
                if(b.enemy!=null && update)fights.goal(b);
            }else if(update && (b.near || b.enemy!=null || b.s.flying() || b.s.aquatic() || due(tick,b.phase,15)))think(b);
        }
        // FIFO avoids starving later bodies. Replaces stale destinations in place.
        int started=0;
        long end=System.nanoTime()+1_800_000;
        while(!paths.isEmpty() && started<7 && (started==0 || System.nanoTime()<end)){
            var request=paths.pollFirstEntry();
            Body b=request.getKey();
            if(!b.mob.isValid() || b.ridden() || b.stun>tick)continue;
            Location goal=request.getValue();
            if(!world.isChunkLoaded(goal.getBlockX()>>4,goal.getBlockZ()>>4))continue;
            started++;pathCount++;
            b.previousGoal=goal;b.nextPath=tick+(b.near?15:45);
            b.mob.getPathfinder().moveTo(goal,1.05);
        }
        pathPeak=max(pathPeak,started);
        for(Player p:players)if(due(tick,p.getEntityId(),6))frame(p);
        if(tick%200==0)rest.values().removeIf(t->t<tick);
    }
    void cancelPath(Body b){
        paths.remove(b);b.previousGoal=null;
        if(b.mob.getPathfinder().hasPath())b.mob.getPathfinder().stopPathfinding();
    }
    void follow(Body b,Location goal,Location l,Player owner){
        if(due(tick,b.phase,30)){
            if(b.lastPoint!=null && b.lastPoint.distanceSquared(l)<.12 && l.distanceSquared(goal)>4)b.stuck++;
            else b.stuck=0;
            b.lastPoint=l;
            if(b.stuck>=2){
                cancelPath(b);b.stuck=0;b.wander=null;
                if(owner!=null && l.distanceSquared(owner.getLocation())>36){
                    remove(b,true);owner.sendActionBar(Component.text("Route blocked • call your companion again"));
                }
                return;
            }
        }
        if(b.previousGoal==null || tick>=b.nextPath &&
            (b.previousGoal.distanceSquared(goal)>1 || !b.mob.getPathfinder().hasPath()))paths.put(b,goal);
        if(b.mob.isOnGround() && b.s.motion().equals("hop") && due(tick,b.phase,20))
            b.mob.setVelocity(b.mob.getVelocity().setY(b.s.jump()/120.));
    }
    void think(Body b){
        Player owner=b.wild()?null:Bukkit.getPlayer(b.owner);
        if(!b.wild() && (owner==null || owner.isDead() || !world.equals(owner.getWorld()))){remove(b,true);return;}
        if(b.stun>tick){cancelPath(b);return;}
        Location l=b.pos();
        if(owner!=null && l.distanceSquared(owner.getLocation())>24*24){
            remove(b,true);
            owner.sendActionBar(Component.text("Companion out of range • call again with P"));
            return;
        }
        Location goal=fights.goal(b);
        if(goal==null && owner!=null && owner.getLocation().distanceSquared(l)>6)goal=owner.getLocation();
        if(owner!=null && b.s.aquatic() && l.distanceSquared(owner.getLocation())>110
            && !water(owner.getLocation()) && !water(owner.getLocation().clone().add(0,-.6,0))){
            owner.sendActionBar(Component.text("Back in party • call again near water"));
            remove(b,true);return;
        }
        if(goal==null && owner==null && b.enemy==null){
            if(b.wander==null || l.distanceSquared(b.wander)<3 || due(tick,b.phase,100)){
                int x=l.getBlockX()+random.nextInt(15)-7,z=l.getBlockZ()+random.nextInt(15)-7;
                if(allowed(x,z) && FieldGuide.habitat(x,z)==b.s.home()){
                    Block base=surface(x,z);
                    if(b.s.flying() || b.s.aquatic()==(base.getType()==Material.WATER))b.wander=base.getLocation().add(.5,1,.5);
                }
            }
            goal=b.wander;
        }
        if(b.s.flying() || b.s.aquatic()){
            Vector v=goal==null?new Vector():goal.toVector().subtract(l.toVector());
            // A hovering bird needs an absolute altitude, including while its owner stands still.
            double hover=goal!=null?goal.getY()+1.65:owner!=null?owner.getLocation().getY()+1.65:
                surface(l.getBlockX(),l.getBlockZ()).getY()+2.65;
            double y=b.s.flying()?max(-.24,min(.25,(hover-l.getY()+sin(tick*.08)*.35)*.16)):buoyancy(l);
            v.setY(0);if(v.lengthSquared()>.1)v.normalize().multiply(b.s.pace()/165.0);
            if(b.s.aquatic() && !wetAhead(l,v))v.zero();
            if(b.s.aquatic() && !wetAhead(l,new Vector()))y=-.35;
            if(b.s.flying() && !l.clone().add(v).add(0,.2,0).getBlock().isPassable())y=.32;
            face(b,v);b.mob.setVelocity(v.setY(y));
        }else if(goal!=null)follow(b,goal,l,owner);
        else cancelPath(b);
    }
    void face(Body b,Vector v){
        if(v.lengthSquared()>.001)b.mob.setRotation((float)toDegrees(atan2(-v.getX(),v.getZ())),0);
    }
    boolean wetAhead(Location l,Vector v){
        Location ahead=l.clone().add(v.clone().multiply(3));
        return water(ahead) || water(ahead.add(0,-.55,0));
    }
    double buoyancy(Location l){return water(l.clone().add(0,.32,0))?.16:water(l)?.06:-.04;}
    void ride(Body b){
        if(b.wild() || !(b.mob.getPassengers().getFirst() instanceof Player p) || !p.getUniqueId().equals(b.owner)){b.mob.eject();return;}
        int mask=tick-b.lastInput<min(16,9+p.getPing()/50) && b.stun<=tick?b.steer:0;
        Vector f=b.heading==null?p.getLocation().getDirection().setY(0):b.heading.clone();
        if(f.lengthSquared()<.001)f=new Vector(0,0,1);
        f.normalize();
        int forward=(mask&1)-((mask>>1)&1),side=((mask>>2)&1)-((mask>>3)&1);
        Vector v=f.clone().multiply(forward).add(new Vector(f.getZ(),0,-f.getX()).multiply(side));
        if(v.lengthSquared()>0)v.normalize().multiply(b.s.pace()/100.);
        double y=b.mob.getVelocity().getY();
        boolean up=(mask&16)!=0;
        if(b.s.flying()){
            y=up?b.s.jump()/160.:(mask&32)!=0?-.34:sin(tick*.12)*.025;
            if(b.pos().getY()>world.getMaxHeight()-6)y=min(0,y);
        }else if(b.s.aquatic()){
            y=buoyancy(b.pos());
            if(!wetAhead(b.pos(),v))v.zero();
            if(!wetAhead(b.pos(),new Vector()))y=-.35;
        }else if(up && b.mob.isOnGround())y=b.s.jump()/100.;
        face(b,f);b.mob.setFallDistance(0);b.mob.setVelocity(v.setY(y));
    }
    void frame(Player p){
        Body mine=out.get(p.getUniqueId());
        Location l=p.getLocation();
        Body focus=journal.sight(p);
        var previous=sent.get(p.getUniqueId());
        boolean delta=previous!=null && !due(tick,p.getEntityId(),60);
        Map<Integer,String> current=new HashMap<>();
        StringBuilder buf=new StringBuilder(plugin.hub(l)?"Town":FieldGuide.habitat(l.getBlockX(),l.getBlockZ()).title)
            .append('|').append(mine==null?-1:mine.mob.getEntityId()).append('|').append(mine!=null && mine.aim>tick?1:0)
            .append('|').append(mine!=null && mine.ridden()?1:0).append('|').append(book.count(p.getUniqueId()))
            .append('|').append(focus==null?-1:focus.mob.getEntityId()).append('|').append(journal.seconds(p));
        if(delta)buf.append("|d");
        for(Body b:bodies.values()){
            double distance=l.distanceSquared(b.pos());
            if(distance>64*64)continue;
            if(due(tick,p.getEntityId(),30) && distance<16*16 && !journal.seen(p,b.s.id()) && p.hasLineOfSight(b.mob)){
                Vector dir=b.mob.getEyeLocation().toVector().subtract(p.getEyeLocation().toVector());
                if(dir.lengthSquared()>.01 && dir.normalize().dot(l.getDirection())>.77)journal.observe(p,b.s.id(),false);
            }
            int id=b.mob.getEntityId();
            String row=b.s.id()+"|"+(int)ceil(b.mob.getHealth())+"|"+(b.wild()?1:0)+"|"+(tick-b.attackAt<10?1:0)
                +"|"+max(0,b.next-tick)+"|"+b.level+"|"+fights.move(b);
            current.put(id,row);
            if(!delta || !row.equals(previous.get(id)))buf.append('\n').append(id).append('|').append(row);
        }
        if(delta)for(int id:previous.keySet())if(!current.containsKey(id))buf.append("\n-").append(id);
        sent.put(p.getUniqueId(),current);
        byte[] bytes=buf.toString().getBytes(StandardCharsets.UTF_8);
        frameBytes+=bytes.length;
        p.sendPluginMessage(plugin,CHANNEL,bytes);
    }
    @Override public void onPluginMessageReceived(String channel,Player p,byte[] data){
        if(!CHANNEL.equals(channel) || !plugin.active(p) || p.isDead() || data.length<1 || data.length>37)return;
        if(data[0]==11 && data.length==1 && railway!=null){railway.finish(p,true);return;}
        if(data.length==5 && (data[0]==2 || data[0]==12 || data[0]==13)){
            if(p.getOpenInventory().getType()!=org.bukkit.event.inventory.InventoryType.CRAFTING
                || tick<=lastClick.getOrDefault(p.getUniqueId(),-1))return;
            lastClick.put(p.getUniqueId(),tick);
            fights.click(p,data[0],java.nio.ByteBuffer.wrap(data,1,4).getInt());
            return;
        }
        if(data[0]>=6 && data[0]<=10){
            if(p.getOpenInventory().getType()==org.bukkit.event.inventory.InventoryType.CRAFTING)journal.command(p,data);
            return;
        }
        Body b=out.get(p.getUniqueId());
        if(data[0]==1 && data.length==1 && p.getOpenInventory().getType()==org.bukkit.event.inventory.InventoryType.CRAFTING){
            if(b!=null)b.aim=0;
            menus.open(p,null,0);return;
        }
        if(b==null)return;
        if(data[0]==2 && data.length==1 && b.aim>tick)fights.target(p,b);
        if(data[0]==3 && data.length==4 && b.ridden()){
            double yaw=((data[2]&255)*256+(data[3]&255))*PI/32768;
            b.steer=data[1]&63;b.lastInput=tick;b.heading=new Vector(-sin(yaw),0,cos(yaw));
        }
        if(data[0]==4 && data.length==1)b.aim=0;
        if(data[0]==5 && data.length==1 && b.ridden())fights.arm(p,b);
    }
}
