package org.pawling.economy;

import org.bukkit.*;
import net.kyori.adventure.text.Component;
import org.bukkit.block.sign.Side;
import org.bukkit.block.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import java.awt.Color;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Town generation is confined to public commons.
 * Parcel furniture is air-only and never rebuilds a completed owner's wall. */
final class Town {
    private final JavaPlugin plugin;
    private final World world;
    private final Ledger ledger;
    private final NamespacedKey vendorKey,frameKey,markerKey;
    private final Path statePath,pixelsPath;
    private final YamlConfiguration state=new YamlConfiguration();
    private final Deque<Runnable> work=new ArrayDeque<>();
    private final Set<String> pending=new HashSet<>();
    private boolean mapStarted;
    private final Set<Long> roads=new HashSet<>();
    private boolean roadsQueued;
    private final Set<String> retiredQueued=new HashSet<>();
    private final NamespacedKey defenderKey;
    private static final int OUTPOST_X=212,OUTPOST_Z=0;
    private final byte[] pixels=new byte[384*384];
    private int revision;
    private boolean stateDirty;
    private int mapChunk;
    private boolean mapBusy;
    private int surveyPhase;
    String surveyStatus(){return "survey="+mapChunk+"/576 furnishings="+work.size();}
    private final Map<String,Byte> palette=new HashMap<>();

    Town(JavaPlugin plugin,World world,Ledger ledger,NamespacedKey vendorKey) throws Exception {
        this.plugin=plugin;this.world=world;this.ledger=ledger;this.vendorKey=vendorKey;
        frameKey=new NamespacedKey(plugin,"town_map");markerKey=new NamespacedKey(plugin,"parcel_marker");
        defenderKey=new NamespacedKey(plugin,"town_defender");
        statePath=plugin.getDataFolder().toPath().resolve("town-v2.yml");
        pixelsPath=plugin.getDataFolder().toPath().resolve("town-map-v2.bin");
        if(Files.exists(statePath))state.load(statePath.toFile());
        Arrays.fill(pixels,color("unknown",new Color(105,105,100)));
        if(Files.exists(pixelsPath)){
            byte[] saved=Files.readAllBytes(pixelsPath);
            if(saved.length==pixels.length){System.arraycopy(saved,0,pixels,0,pixels.length);mapChunk=576;revision++;}
        }
        Bukkit.getScheduler().runTaskTimer(plugin,()->{
            // The survey generates chunks asynchronously first. Avoid a burst
            // of synchronous generation for distant markers on startup.
            if(mapChunk<576)return;
            long deadline=System.nanoTime()+1_500_000L;
            for(int i=0;i<8 && !work.isEmpty() && System.nanoTime()<deadline;i++){
                try{work.removeFirst().run();}catch(RuntimeException ex){plugin.getLogger().warning("Parcel furnishing failed: "+ex.getMessage());}
            }
        },1L,1L);
    }
    private void save(){
        if(!state.getBoolean("built")){flush();return;}
        if(stateDirty)return;
        stateDirty=true;
        Bukkit.getScheduler().runTaskLater(plugin,this::flush,20L);
    }
    void flush(){
        stateDirty=false;
        try{
            Path t=Files.createTempFile(statePath.getParent(),"town-",".tmp");
            try{Files.writeString(t,state.saveToString());Files.move(t,statePath,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            finally{Files.deleteIfExists(t);}
        }catch(IOException ex){throw new IllegalStateException("Cannot save town state",ex);}
    }
    private int x(int dx){return ledger.originX+dx;} private int z(int dz){return ledger.originZ+dz;}
    Block b(int dx,int y,int dz){return world.getBlockAt(x(dx),y,z(dz));}
    void put(int dx,int y,int dz,Material m){b(dx,y,dz).setType(m,false);}
    int radius(){return state.getBoolean("expanded")?18:12;}
    boolean valley(){return state.getBoolean("valley");}
    boolean commons(int xx,int zz){
        if(valley())return Landscape.town(xx,zz);
        return Math.abs(xx-x(0))<=radius() && Math.abs(zz-z(0))<=radius();
    }
    void setup(){
        int y;
        if(!state.getBoolean("built") && world.getGenerator() instanceof Valley && ledger.owners.isEmpty()
            && x(0)==0 && z(0)==0 && ledger.plots.equals(Rules.parcels(0,0,List.of()))){
            state.set("expanded",true);state.set("valley",true);state.set("floor",Landscape.FLOOR);
            new Village(this,Landscape.FLOOR).build();
            world.setSpawnLocation(0,67,3,180f);
            state.set("built",true);flush();
        }
        if(!state.getBoolean("built")){
            // The protected commons was never sellable. This is the only deliberate terrain replacement.
            List<Integer> heights=new ArrayList<>();
            for(int dz=-10;dz<=10;dz+=5)for(int dx=-10;dx<=10;dx+=5)heights.add(world.getHighestBlockYAt(x(dx),z(dz),HeightMap.MOTION_BLOCKING_NO_LEAVES));
            Collections.sort(heights);y=Math.max(world.getMinHeight()+5,Math.min(world.getMaxHeight()-9,heights.get(heights.size()/2)+1));
            Rules.Plot square=new Rules.Plot("town",x(0),z(0),37,37);
            state.set("expanded",ledger.plots.stream().noneMatch(square::intersects));
            state.set("floor",y);save();
            for(int dz=-radius();dz<=radius();dz++)for(int dx=-radius();dx<=radius();dx++){
                // Raised foundation with four-block skirt; no edits outside commons.
                for(int h=y-4;h<y;h++)put(dx,h,dz,Material.COBBLESTONE);
                put(dx,y,dz,Material.STONE_BRICKS);
                for(int h=y+1;h<=y+6;h++)put(dx,h,dz,Material.AIR);
            }
            if(radius()==18){
                new ClassicVillage(this,y).build();
                world.setSpawnLocation(x(0),y+1,z(3),180f);
            }else{
            building(-11,-1,-10,2,y,true);
            building(1,11,-10,2,y,false);
            for(int dx=-2;dx<=2;dx++)for(int dz=3;dz<=11;dz++)put(dx,y,dz,Material.GRAVEL);
            sign(-8,y+1,-3,"land","LAND OFFICE","Buy property");
            sign(4,y+1,-4,"market","SELL GOODS","Right-click");
            sign(8,y+1,-4,"supplies","BUY GOODS","Right-click");
            // Shared stations accessible from the shop interior.
            for(int dx=3;dx<=9;dx+=2){put(dx,y+1,-8,Material.CRAFTING_TABLE);put(dx,y+1,-6,Material.FURNACE);}
            // Exit path and safe world spawn.
            world.setSpawnLocation(x(0),y+1,z(7));
            }
            state.set("built",true);flush();
        } else y=state.getInt("floor");
        if(radius()==18)vendors(y);
        else{
        buildGuilds(y);
        sign(-2,y+1,4,"swamp","Frost Mart","Balls & ice");
        sign(2,y+1,4,"heal","+ Heal party +","Free care");
        put(3,y+1,9,Material.LODESTONE);
        put(9,y+1,9,Material.CRYING_OBSIDIAN);
        sign(3,y+2,9,"travel:mine","MINER","Cave • /spawn");
        sign(9,y+2,9,"travel:war","WARRIOR","Outpost • PvP");
        for(int dx=-4;dx<=-3;dx++)for(int dz=6;dz<=7;dz++){
            put(dx,y-1,dz,Material.STONE_BRICKS);
            put(dx,y,dz,Material.WATER);
        }
        sign(-4,y+1,5,"well","WATER","Use a bucket");
        }
        installMaps(y);
        for(Rules.Plot retired:ledger.retired)retireMarkers(retired);
        planRoads();
        ensureGolems();
        Bukkit.getScheduler().runTaskLater(plugin,()->{if(plugin.isEnabled()){ensureGolems();installMaps(y);if(radius()==18)vendors(y);}},100L);
        for(Rules.Plot p:ledger.plots){
            enqueueCorners(p);
            if(ledger.owners.containsKey(p.id()))enqueueWall(p);
        }
        plugin.getLogger().info("Town ready at "+x(0)+", "+z(0)+". Terrain survey and parcel markers populate in batches.");
    }
    private void vendors(int y){
        if(valley()){new Village(this,y).vendors();return;}
        new ClassicVillage(this,y).vendors();
    }
    boolean well(Location l){
        if(valley())return world.equals(l.getWorld()) && l.getBlockY()==floor()
            && l.getBlockX()>=4 && l.getBlockX()<=5 && l.getBlockZ()>=2 && l.getBlockZ()<=3;
        return world.equals(l.getWorld()) && l.getBlockY()==floor()
            && l.getBlockX()>=x(-4) && l.getBlockX()<=x(-3)
            && l.getBlockZ()>=z(6) && l.getBlockZ()<=z(7);
    }
    int floor(){return state.getInt("floor");}
    boolean farm(Location l){
        if(valley())return world.equals(l.getWorld()) && Landscape.field(l.getBlockX(),l.getBlockZ()) && l.getBlockY()>=floor() && l.getBlockY()<=floor()+2;
        int a=radius()==18?2:-11,c=radius()==18?10:7;return l.getWorld().equals(world) && l.getBlockX()>=x(a) && l.getBlockX()<=x(a+4) && l.getBlockZ()>=z(c) && l.getBlockZ()<=z(c+4) && l.getBlockY()>=floor() && l.getBlockY()<=floor()+2;}
    boolean road(Location l){return valley() && (Landscape.platform(l.getBlockX(),l.getBlockZ()) || Landscape.field(l.getBlockX(),l.getBlockZ())) || roads.contains(key(l.getBlockX(),l.getBlockZ()));}
    private long key(int x,int z){return ((long)x<<32)|(z&0xffffffffL);}
    String parcelSign(Block b){
        if(b.getState() instanceof Sign s)return s.getPersistentDataContainer().get(markerKey,PersistentDataType.STRING);
        return null;
    }
    String vendor(Entity e){return e.getPersistentDataContainer().get(vendorKey,PersistentDataType.STRING);}
    boolean defender(Entity e){return e.getPersistentDataContainer().has(defenderKey,PersistentDataType.BYTE);}
    Location minePad(){if(valley())return new Location(world,-12.5,67,Village.MINE+2.5);return new Location(world,x(radius()==18?-3:3)+0.5,floor()+1,z(radius()==18?13:9)+0.5);}
    Job pad(Block block){
        int h=block.getY()-floor();
        if(valley()){
            if(block.getX()!=-13 || h<1 || h>2)return null;
            return switch(block.getZ()){case Village.MINE+2->Job.MINER;case Village.ARMORY+2->Job.WARRIOR;default->null;};
        }
        if(radius()==18){
            if(block.getZ()!=z(13) || (h!=1 && h!=2))return null;
            return block.getX()==x(-3)?Job.MINER:block.getX()==x(12)?Job.WARRIOR:null;
        }
        if(block.getZ()!=z(9) || (h!=1 && h!=2))return null;
        if(h==2 && block.getType()!=Material.OAK_SIGN)return null;
        if(block.getX()==x(3) && b(3,floor()+1,9).getType()==Material.LODESTONE)return Job.MINER;
        if(block.getX()==x(9) && b(9,floor()+1,9).getType()==Material.CRYING_OBSIDIAN)return Job.WARRIOR;
        return null;
    }
    Location armory(){if(valley())return new Location(world,-10.5,67,Village.ARMORY+.5);return new Location(world,x(radius()==18?12:9)+0.5,floor()+1,z(radius()==18?11:8)+0.5);}
    String counter(Block block){
        if(valley())return block.getX()==-13 && block.getY()==67 && Math.abs(block.getZ()-Village.CLINIC)<=3
            && Math.abs(block.getZ()-Village.CLINIC)>=2 ? (block.getZ()>Village.CLINIC?"heal":"swamp"):null;
        if(radius()!=18 || block.getY()!=floor()+1 || block.getZ()!=z(-12))return null;
        int dx=block.getX()-x(0);
        return Math.abs(dx)>3?null:dx>0?"heal":"swamp";
    }
    private int arrival;
    Location arrival(){
        if(radius()!=18)return spawn();
        if(valley()){
            for(int i=0;i<25;i++){
                int slot=Math.floorMod(arrival++*13,25);
                Location at=new Location(world,-4.5+slot%5,floor()+1,Village.STORE-1.5+slot/5,90f,0);
                if(world.getNearbyPlayers(at,.8).isEmpty())return at;
            }
            return new Location(world,-2.5,floor()+1,Village.STORE+.5,90f,0);
        }
        for(int i=0;i<40;i++){
            int index=Math.floorMod(arrival++*13,40);
            Location at=new Location(world,x(index%10-5)+.5,floor()+1,z(index/10+2)+.5,180f,0);
            if(world.getNearbyPlayers(at,1.1).isEmpty())return at;
        }
        return spawn();
    }
    Location spawn(){return new Location(world,x(0)+0.5,floor()+1,z(radius()==18?3:7)+0.5);}
    Location outpost(){
        int y=state.getInt("outpost-y",Integer.MIN_VALUE);
        if(y==Integer.MIN_VALUE){
            y=Math.max(world.getSeaLevel()+1,world.getHighestBlockYAt(OUTPOST_X,OUTPOST_Z,HeightMap.MOTION_BLOCKING_NO_LEAVES));
            y=Math.min(world.getMaxHeight()-5,y);
            for(int xx=OUTPOST_X-3;xx<=OUTPOST_X+3;xx++)for(int zz=OUTPOST_Z-3;zz<=OUTPOST_Z+3;zz++){
                world.getBlockAt(xx,y,zz).setType(Material.COBBLESTONE,false);
                for(int h=1;h<=3;h++)world.getBlockAt(xx,y+h,zz).setType(Material.AIR,false);
            }
            for(int dx:new int[]{-3,3})for(int dz:new int[]{-3,3})world.getBlockAt(OUTPOST_X+dx,y+1,OUTPOST_Z+dz).setType(Material.TORCH,false);
            state.set("outpost-y",y);save();
        }
        return new Location(world,OUTPOST_X+0.5,y+1,OUTPOST_Z+0.5);
    }
    private void buildGuilds(int y){
        if(!state.getBoolean("guilds-v3")){
            state.set("migrated-layout",!ledger.retired.isEmpty());
            // The old shop was on protected commons; leave the land office and map intact.
            for(int dx=1;dx<=12;dx++)for(int dz=-12;dz<=12;dz++){
                put(dx,y,dz,Material.STONE_BRICKS);
                for(int h=1;h<=6;h++)put(dx,y+h,dz,Material.AIR);
            }
            // Two separate stands with roof, counter and resident vendor.
            stall(2,6,-10,-6,y,Material.GREEN_WOOL,"market","SELL GOODS");
            stall(8,12,-10,-6,y,Material.BLUE_WOOL,"supplies","BUY GOODS");
            guild(1,5,-3,1,y,Job.LUMBERJACK,Material.SPRUCE_PLANKS,Material.CRAFTING_TABLE,Material.CRAFTING_TABLE);
            guild(7,11,-3,1,y,Job.HUNTER,Material.RED_WOOL,Material.FURNACE,Material.CRAFTING_TABLE);
            guild(1,5,5,10,y,Job.MINER,Material.COBBLESTONE,Material.FURNACE,Material.FURNACE);
            guild(7,11,5,10,y,Job.WARRIOR,Material.GRAY_WOOL,Material.GRINDSTONE,Material.CRAFTING_TABLE);
            guild(-11,-7,3,6,y,Job.FARMER,Material.GREEN_WOOL,Material.COMPOSTER,Material.CRAFTING_TABLE);
            for(int dx=-11;dx<=-7;dx++)for(int dz=7;dz<=11;dz++){
                put(dx,y,dz,dx==-9 && dz==9?Material.WATER:Material.FARMLAND);
                if(!(dx==-9 && dz==9))put(dx,y+1,dz,Material.WHEAT);
            }
            // Beacon at horizontal world origin on a complete iron base.
            for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)put(dx,y,dz,Material.IRON_BLOCK);
            put(0,y+1,0,Material.BEACON);
            for(int h=y+2;h<world.getMaxHeight();h++){
                Block beam=b(0,h,0);
                if(!beam.getType().isAir())beam.setType(Material.AIR,false);
            }
            world.setSpawnLocation(x(0),y+1,z(7));
            state.set("guilds-v3",true);save();
        }
        ensureVendor(4,y+1,-8,"market","Sell goods");
        ensureVendor(10,y+1,-8,"supplies","Buy goods");
    }
    private void stall(int x1,int x2,int z1,int z2,int y,Material roof,String kind,String title){
        for(int dx=x1;dx<=x2;dx++)for(int dz=z1;dz<=z2;dz++){
            put(dx,y+3,dz,roof);
            if((dx==x1 || dx==x2)&&(dz==z1 || dz==z2))for(int h=1;h<=2;h++)put(dx,y+h,dz,Material.OAK_FENCE);
            if(dz==z2 && dx>x1 && dx<x2)put(dx,y+1,dz,Material.OAK_SLAB);
        }
        sign((x1+x2)/2,y+1,z2+1,kind,title,"Right-click");
    }
    private void guild(int x1,int x2,int z1,int z2,int y,Job job,Material roof,Material a,Material c){
        for(int dx=x1;dx<=x2;dx++)for(int dz=z1;dz<=z2;dz++){
            put(dx,y,dz,Material.OAK_PLANKS);put(dx,y+4,dz,roof);
            if((dx==x1 || dx==x2)&&(dz==z1 || dz==z2))for(int h=1;h<=3;h++)put(dx,y+h,dz,Material.OAK_LOG);
        }
        put(x1+1,y+1,z1+1,a);put(x2-1,y+1,z1+1,c);
        if(job==Job.MINER){put(x1+1,y+1,z1+2,Material.BLAST_FURNACE);put(x2-1,y+1,z1+2,Material.FURNACE);}
        sign((x1+x2)/2,y+1,z1,"job:"+job.name(),job.hall,"Join / trade");
    }
    void ensureVendor(int dx,int y,int dz,String kind,String title){
        Location loc=new Location(world,x(dx)+0.5,y,z(dz)+0.5);
        boolean present=false;
        for(Entity e:world.getNearbyEntities(loc,2,2,2))if(e instanceof Villager && kind.equals(vendor(e))){
            if(present)e.remove();
            present=true;
        }
        if(present)return;
        world.spawn(loc,Villager.class,v->{v.setAI(false);v.setInvulnerable(true);v.setPersistent(true);v.setSilent(true);v.customName(Component.text(title));v.setCustomNameVisible(true);v.getPersistentDataContainer().set(vendorKey,PersistentDataType.STRING,kind);});
    }
    boolean nearTown(Location l){
        return world.equals(l.getWorld()) && Math.abs(l.getBlockX()-x(0))<=radius()+6 && Math.abs(l.getBlockZ()-z(0))<=(valley()?46:radius()+6);
    }
    private List<IronGolem> guards(){
        return world.getEntitiesByClass(IronGolem.class).stream()
            .filter(g->!g.isDead() && (defender(g) || nearTown(g.getLocation())))
            .sorted(java.util.Comparator.comparing(this::defender)).toList();
    }
    boolean full(IronGolem incoming){
        return guards().stream().filter(g->!g.equals(incoming)).limit(3).count()>=3;
    }
    void ensureGolems(){
        int count=0;
        for(IronGolem g:guards()){
            if(count>=3){g.remove();continue;}
            if(defender(g) && !nearTown(g.getLocation()))g.teleport(spawn());
            count++;
        }
        for(int i=count;i<2;i++){
            int dx=i==0?-2:6;
            world.spawn(new Location(world,x(dx)+0.5,floor()+1,z(3)+0.5),IronGolem.class,g->{
                g.setPlayerCreated(true);g.setPersistent(true);g.setInvulnerable(true);
                g.getPersistentDataContainer().set(defenderKey,PersistentDataType.BYTE,(byte)1);
            });
        }
    }
    // BFS on aligned 2x2 cells, sharing road segments and never crossing deeds.
    private boolean roadCell(int xx,int zz){
        for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++){
            int ax=xx+dx,az=zz+dz;
            if(!Rules.settlement(ax,az) || (commons(ax,az) || valley() && (Landscape.platform(ax,az) || Landscape.field(ax,az))))return false;
            if(ledger.plots.stream().anyMatch(p->p.contains(ax,az)))return false;
        }
        return true;
    }
    private boolean adjacent(Rules.Plot p,int xx,int zz){
        return (xx+2==p.minX() || xx==p.maxX()+1) && zz<=p.maxZ() && zz+1>=p.minZ()
            || (zz+2==p.minZ() || zz==p.maxZ()+1) && xx<=p.maxX() && xx+1>=p.minX()
            || (xx+3==p.minX() || xx==p.maxX()+2) && zz<=p.maxZ() && zz+1>=p.minZ()
            || (zz+3==p.minZ() || zz==p.maxZ()+2) && xx<=p.maxX() && xx+1>=p.minX();
    }
    private void planRoads(){
        if(roadsQueued)return;roadsQueued=true;
        int sx=x(radius()+1),sz=z(valley()?6:2);
        if(!roadCell(sx,sz))return;
        long root=key(sx,sz);
        Map<Long,Long> parent=new HashMap<>();Deque<Long> queue=new ArrayDeque<>();
        parent.put(root,root);queue.add(root);
        if(valley() && roadCell(-2,-42)){
            long west=key(-2,-42);parent.put(west,west);queue.add(west);
        }
        if(valley() && roadCell(-2,41)){
            long south=key(-2,41);parent.put(south,south);queue.add(south);
        }
        Map<String,Long> endpoints=new HashMap<>();
        while(!queue.isEmpty() && endpoints.size()<ledger.plots.size()){
            long k=queue.removeFirst();int xx=(int)(k>>32),zz=(int)k;
            for(Rules.Plot p:ledger.plots)if(adjacent(p,xx,zz))endpoints.putIfAbsent(p.id(),k);
            for(int[] delta:new int[][]{{2,0},{-2,0},{0,2},{0,-2}}){
                int nx=xx+delta[0],nz=zz+delta[1];long n=key(nx,nz);
                if(!parent.containsKey(n) && roadCell(nx,nz)){parent.put(n,k);queue.add(n);}
            }
        }
        for(var endpoint:endpoints.entrySet()){
            long k=endpoint.getValue();
            Rules.Plot plot=ledger.plots.stream().filter(p->p.id().equals(endpoint.getKey())).findFirst().orElseThrow();
            int ex=(int)(k>>32),ez=(int)k;
            int px=Math.max(plot.minX(),Math.min(plot.maxX(),ex)),pz=Math.max(plot.minZ(),Math.min(plot.maxZ(),ez));
            if(!ledger.owners.containsKey(plot.id()) && !state.getBoolean("entry."+plot.id())){
                work.add(()->{corner(plot,px,pz);state.set("entry."+plot.id(),true);save();});
            }
            while(true){
                int xx=(int)(k>>32),zz=(int)k;
                for(int dx=0;dx<2;dx++)for(int dz=0;dz<2;dz++)roads.add(key(xx+dx,zz+dz));
                if(k==parent.get(k))break;k=parent.get(k);
            }
        }
        if(endpoints.size()!=ledger.plots.size())plugin.getLogger().warning("Could not route all parcel roads without crossing existing deeds.");
        if(!state.getBoolean("roads-v3")){
            for(long k:roads)work.add(()->roadBlock((int)(k>>32),(int)k));
            work.add(()->{state.set("roads-v3",true);save();});
        }
    }
    private void retireMarkers(Rules.Plot p){
        String id="retired."+p.id();
        if(state.getBoolean(id) || !retiredQueued.add(id))return;
        for(int xx:new int[]{p.minX(),p.maxX()})for(int zz:new int[]{p.minZ(),p.maxZ()})work.add(()->{
            for(int yy=world.getMinHeight();yy<world.getMaxHeight();yy++){
                Block sign=world.getBlockAt(xx,yy,zz);
                if(p.id().equals(parcelSign(sign))){
                    sign.setType(Material.AIR,false);
                    Block post=sign.getRelative(BlockFace.DOWN);
                    if(post.getType()==Material.OAK_FENCE)post.setType(Material.AIR,false);
                }
            }
        });
        work.add(()->{state.set(id,true);save();});
    }
    private void roadBlock(int xx,int zz){
        Block top=world.getHighestBlockAt(xx,zz,HeightMap.MOTION_BLOCKING_NO_LEAVES);
        String n=top.getType().name();
        if(top.getType()==Material.DIRT_PATH)return;
        // Avoid replacing player buildings; cut only natural tree columns on a fresh layout.
        if(!state.getBoolean("migrated-layout")){
            while((Tag.LOGS.isTagged(top.getType()) || Tag.LEAVES.isTagged(top.getType())) && top.getY()>world.getMinHeight()+1){
                top.setType(Material.AIR,false);top=top.getRelative(BlockFace.DOWN);
            }
            n=top.getType().name();
        }
        // Never replace constructed blocks or trees; natural obstructions can be cleared by the teacher.
        if(n.contains("GRASS") || n.contains("DIRT") || n.contains("SAND") || n.equals("GRAVEL") || n.equals("STONE") || n.equals("SNOW_BLOCK") || n.equals("WATER"))
            top.setType(Material.DIRT_PATH,false);
    }
    private void building(int x1,int x2,int z1,int z2,int y,boolean land){
        for(int dz=z1;dz<=z2;dz++)for(int dx=x1;dx<=x2;dx++){
            put(dx,y,dz,Material.OAK_PLANKS);
            boolean edge=dx==x1 || dx==x2 || dz==z1 || dz==z2;
            for(int h=1;h<=4;h++){
                if(!edge)continue;
                boolean door=dz==z2 && Math.abs(dx-(x1+x2)/2)<=1 && h<=3;
                boolean corner=(dx==x1 || dx==x2)&&(dz==z1 || dz==z2);
                boolean window=h==2 && dz!=z1 && !corner && (dx+dz)%3==0;
                put(dx,y+h,dz,door?Material.AIR:corner?Material.OAK_LOG:window?Material.GLASS:Material.OAK_PLANKS);
            }
            put(dx,y+5,dz,land?Material.SPRUCE_PLANKS:Material.COBBLESTONE);
        }
        // Floor torches, positioned away from map wall and vendor signs.
        put(x1+1,y+1,z2-1,Material.TORCH);put(x2-1,y+1,z2-1,Material.TORCH);
    }
    void sign(int dx,int y,int dz,String key,String title,String detail){
        Block block=b(dx,y,dz);block.setType(Material.OAK_SIGN,false);
        Sign s=(Sign)block.getState();var front=s.getSide(Side.FRONT);
        front.line(0,Component.text(title));front.line(1,Component.text(detail));front.line(2,Component.text("Right-click"));
        s.getPersistentDataContainer().set(vendorKey,PersistentDataType.STRING,key);s.setWaxed(true);s.update(true,false);
    }
    private final List<MapView> maps=new ArrayList<>();
    private final Set<UUID> viewers=new HashSet<>();
    private int mapX(){return radius()==18?-11:-7;}
    private int mapZ(){if(valley())return Village.LAND-3;return radius()==18?-15:-9;}
    void showMaps(Player p){
        Location l=p.getLocation();
        if(Math.abs(l.getBlockX()-x(mapX()))>15 || Math.abs(l.getBlockZ()-z(mapZ()))>15){
            viewers.remove(p.getUniqueId());return;
        }
        if(viewers.add(p.getUniqueId()))maps.forEach(p::sendMap);
    }
    void forget(Player p){viewers.remove(p.getUniqueId());}
    private void installMaps(int y){
        viewers.clear();
        maps.clear();
        Set<Integer> ids=new HashSet<>();
        for(int row=0;row<3;row++)for(int col=0;col<3;col++){
            int index=row*3+col;
            String key="maps."+index;
            MapView view=state.contains(key)?Bukkit.getMap(state.getInt(key)):null;
            if(view==null || !ids.add(view.getId())){view=Bukkit.createMap(world);ids.add(view.getId());state.set(key,view.getId());save();}
            view.setWorld(world);view.setScale(MapView.Scale.CLOSEST);
            view.setCenterX(-128+128*col);view.setCenterZ(-128+128*row);
            view.setTrackingPosition(false);view.setUnlimitedTracking(false);view.setLocked(true);
            for(MapRenderer renderer:new ArrayList<>(view.getRenderers()))view.removeRenderer(renderer);
            final int rr=row,cc=col;
            view.addRenderer(new MapRenderer(false){
                private int rendered=-1;
                @Override public void render(MapView v,MapCanvas canvas,Player p){
                    if(rendered==revision)return;
                    for(int z=0;z<128;z++)for(int x=0;x<128;x++)canvas.setPixel(x,z,pixels[(rr*128+z)*384+cc*128+x]);
                    rendered=revision;
                }
            });
            ItemStack item=new ItemStack(Material.FILLED_MAP);
            MapMeta meta=(MapMeta)item.getItemMeta();meta.setMapView(view);item.setItemMeta(meta);
            Location loc=new Location(world,x(mapX()-1+col)+0.5,y+4-row+0.5,z(mapZ())+0.5);
            ItemFrame frame=null;
            for(Entity entity:world.getNearbyEntities(loc,0.8,0.8,0.8)){
                if(entity instanceof ItemFrame f && f.getLocation().getBlock().equals(loc.getBlock()) && f.getPersistentDataContainer().has(frameKey)){
                    if(frame==null && Objects.equals(f.getPersistentDataContainer().get(frameKey,PersistentDataType.INTEGER),index))frame=f;
                    else f.remove();
                }
            }
            if(frame==null){
                frame=world.spawn(loc,ItemFrame.class,f->{f.setFacingDirection(BlockFace.SOUTH,true);f.setFixed(true);f.getPersistentDataContainer().set(frameKey,PersistentDataType.INTEGER,index);});
            }
            maps.add(view);
            frame.setFacingDirection(BlockFace.SOUTH,true);frame.setRotation(Rotation.NONE);
            frame.setItem(item,false);frame.setFixed(true);frame.setInvulnerable(true);
        }
        if(!mapStarted && mapChunk<576){mapStarted=true;Bukkit.getScheduler().runTaskTimer(plugin,this::survey,1L,2L);}
    }
    private byte color(String name,Color c){return palette.computeIfAbsent(name,k->MapPalette.matchColor(c));}
    private byte surface(Material m,int height){
        String n=m.name();
        Color c;
        if(n.contains("WATER") || n.contains("KELP") || n.contains("SEAGRASS"))c=new Color(50,92,190);
        else if(n.contains("LAVA"))c=new Color(210,72,10);
        else if(n.contains("SNOW") || n.contains("ICE"))c=new Color(226,235,240);
        else if(n.contains("SAND"))c=new Color(219,202,140);
        else if(n.contains("LEAVES") || n.contains("LOG"))c=new Color(53,112,49);
        else if(n.contains("GRASS") || n.contains("MOSS") || n.contains("FERN"))c=new Color(115,162,72);
        else if(n.contains("STONE") || n.contains("GRAVEL") || n.contains("DEEPSLATE"))c=new Color(120,125,126);
        else if(n.contains("DIRT") || n.contains("MUD"))c=new Color(126,94,66);
        else if(n.contains("PLANK") || n.contains("WOOD"))c=new Color(163,123,75);
        else c=new Color(119,147,77);
        int shade=Math.max(-16,Math.min(24,(height-64)/3));
        Color shaded=new Color(Math.max(0,Math.min(255,c.getRed()+shade)),Math.max(0,Math.min(255,c.getGreen()+shade)),Math.max(0,Math.min(255,c.getBlue()+shade)));
        return color(n+":"+shade,shaded);
    }
    private void survey(){
        if(mapBusy || mapChunk>=576)return;
        // Prewarm both travel corridors before the outer settlement. Yield to
        // busy ticks, and publish the nine finished maps only once.
        if(!world.getPlayers().isEmpty()){
            // Allow slow progress under steady load, never launch a burst to catch up.
            double cost=Bukkit.getAverageTickTime();
            if(++surveyPhase % (cost>45?30:cost>35?8:3)!=0)return;
        }
        int index=mapChunk;
        int cx=index<24?0:(index-24)%23-12,cz=-12+(index<24?index:(index-24)/23);
        if(index>=24 && cx>=0)cx++;
        final int column=cx;
        mapBusy=true;
        world.getChunkAtAsync(cx,cz,true).whenComplete((chunk,error)->{
            if(!plugin.isEnabled())return;
            Bukkit.getScheduler().runTask(plugin,()->{
                try{
                    if(error!=null || chunk==null){plugin.getLogger().warning("Map chunk unavailable; retrying");return;}
                    int bx=column*16,bz=cz*16;
                    for(int dz=0;dz<16;dz++)for(int dx=0;dx<16;dx++){
                        int wx=bx+dx,wz=bz+dz;
                        Block top=world.getHighestBlockAt(wx,wz,HeightMap.MOTION_BLOCKING);
                        pixels[(wz+192)*384+wx+192]=surface(top.getType(),top.getY());
                    }
                    mapChunk++;if(mapChunk==576){revision++;viewers.clear();}
                    if(mapChunk==576){Files.write(pixelsPath,pixels);plugin.getLogger().info("All nine terrain maps completed.");}
                }catch(Exception ex){plugin.getLogger().warning("Survey: "+ex.getMessage());}
                finally{mapBusy=false;}
            });
        });
    }
    private Block surfaceAir(int x,int z){
        int y=world.getHighestBlockYAt(x,z,HeightMap.MOTION_BLOCKING_NO_LEAVES)+1;
        if(y<world.getMinHeight()+1 || y+1>=world.getMaxHeight())return null;
        Block b=world.getBlockAt(x,y,z);
        // Walk down past leaves or tree trunks to locate actual ground;
        // never replace existing vegetation, furniture or player blocks.
        return b.getType().isAir()?b:null;
    }
    private void enqueueCorners(Rules.Plot p){
        String id="corners."+p.id();
        if(state.getBoolean(id) || !pending.add(id))return;
        for(int x:new int[]{p.minX(),p.maxX()})for(int z:new int[]{p.minZ(),p.maxZ()})work.add(()->corner(p,x,z));
        work.add(()->{state.set(id,true);save();pending.remove(id);});
    }
    private void corner(Rules.Plot p,int x,int z){
        // Idempotent if interrupted while the sign was being created.
        for(int y=world.getMinHeight();y<world.getMaxHeight();y++){
            Block b=world.getBlockAt(x,y,z);
            if(b.getType().name().endsWith("_SIGN") && b.getState() instanceof Sign s &&
               p.id().equals(s.getPersistentDataContainer().get(markerKey,PersistentDataType.STRING)))return;
        }
        Block post=surfaceAir(x,z);if(post==null || !post.getRelative(BlockFace.UP).getType().isAir())return;
        post.setType(Material.OAK_FENCE,false);
        Block signBlock=post.getRelative(BlockFace.UP);signBlock.setType(Material.OAK_SIGN,false);
        Sign s=(Sign)signBlock.getState();var front=s.getSide(Side.FRONT);
        front.line(0,Component.text("Parcel "+p.id().replace("parcel-","").replace("plot-","L")));
        front.line(1,Component.text(p.squareFeet()+" ft²"));front.line(2,Component.text("X:"+x+" Z:"+z));front.line(3,Component.text("Click to buy"));
        s.setWaxed(true);s.getPersistentDataContainer().set(markerKey,PersistentDataType.STRING,p.id());s.update(true,false);
    }
    boolean unownedMarker(Block block){
        Rules.Plot p=ledger.plots.stream().filter(q->q.contains(block.getX(),block.getZ())).findFirst().orElse(null);
        if(p==null || ledger.owners.containsKey(p.id()))return false;
        if(block.getX()!=p.minX() && block.getX()!=p.maxX() && block.getZ()!=p.minZ() && block.getZ()!=p.maxZ())return false;
        if(block.getState() instanceof Sign s)return p.id().equals(s.getPersistentDataContainer().get(markerKey,PersistentDataType.STRING));
        return block.getType()==Material.OAK_FENCE && block.getRelative(BlockFace.UP).getState() instanceof Sign s &&
            p.id().equals(s.getPersistentDataContainer().get(markerKey,PersistentDataType.STRING));
    }
    void enqueueWall(Rules.Plot p){
        String id="walls."+p.id();
        if(state.getBoolean(id) || !pending.add(id))return;
        for(int x=p.minX();x<=p.maxX();x++)for(int z=p.minZ();z<=p.maxZ();z++){
            if(x!=p.minX() && x!=p.maxX() && z!=p.minZ() && z!=p.maxZ())continue;
            if((x==p.minX() || x==p.maxX()) && (z==p.minZ() || z==p.maxZ()))continue;
            if(roads.contains(key(x-1,z)) || roads.contains(key(x+1,z)) || roads.contains(key(x,z-1)) || roads.contains(key(x,z+1)))continue;
            final int xx=x,zz=z;work.add(()->{
                Block b=surfaceAir(xx,zz);
                // Avoid stacking a second wall after an interrupted queue.
                if(b!=null && b.getRelative(BlockFace.DOWN).getType()!=Material.COBBLESTONE_WALL)
                    b.setType(Material.COBBLESTONE_WALL,false);
            });
        }
        work.add(()->{state.set(id,true);save();pending.remove(id);});
    }
}
