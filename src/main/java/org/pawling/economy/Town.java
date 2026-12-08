package org.pawling.economy;

import org.bukkit.*;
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

/** Town generation is confined to the original 25x25 public commons.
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
    private final byte[] pixels=new byte[384*384];
    private int revision;
    private int mapChunk;
    private boolean mapBusy;
    private final Map<String,Byte> palette=new HashMap<>();

    Town(JavaPlugin plugin,World world,Ledger ledger,NamespacedKey vendorKey) throws Exception {
        this.plugin=plugin;this.world=world;this.ledger=ledger;this.vendorKey=vendorKey;
        frameKey=new NamespacedKey(plugin,"town_map");markerKey=new NamespacedKey(plugin,"parcel_marker");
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
            for(int i=0;i<2 && !work.isEmpty();i++){
                try{work.removeFirst().run();}catch(RuntimeException ex){plugin.getLogger().warning("Parcel furnishing failed: "+ex.getMessage());}
            }
        },1L,1L);
    }
    private void save(){
        try{
            Path t=Files.createTempFile(statePath.getParent(),"town-",".tmp");
            try{Files.writeString(t,state.saveToString());Files.move(t,statePath,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            finally{Files.deleteIfExists(t);}
        }catch(IOException ex){throw new IllegalStateException("Cannot save town state",ex);}
    }
    private int x(int dx){return ledger.originX+dx;} private int z(int dz){return ledger.originZ+dz;}
    private Block b(int dx,int y,int dz){return world.getBlockAt(x(dx),y,z(dz));}
    private void put(int dx,int y,int dz,Material m){b(dx,y,dz).setType(m,false);}
    void setup(){
        int y;
        if(!state.getBoolean("built")){
            // The protected commons was never sellable. This is the only deliberate terrain replacement.
            List<Integer> heights=new ArrayList<>();
            for(int dz=-10;dz<=10;dz+=5)for(int dx=-10;dx<=10;dx+=5)heights.add(world.getHighestBlockYAt(x(dx),z(dz),HeightMap.MOTION_BLOCKING_NO_LEAVES));
            Collections.sort(heights);y=Math.max(world.getMinHeight()+5,Math.min(world.getMaxHeight()-9,heights.get(heights.size()/2)+1));
            state.set("floor",y);save();
            for(int dz=-12;dz<=12;dz++)for(int dx=-12;dx<=12;dx++){
                // Raised foundation with four-block skirt; no edits outside commons.
                for(int h=y-4;h<y;h++)put(dx,h,dz,Material.COBBLESTONE);
                put(dx,y,dz,Material.STONE_BRICKS);
                for(int h=y+1;h<=y+6;h++)put(dx,h,dz,Material.AIR);
            }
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
            state.set("built",true);save();
        } else y=state.getInt("floor");
        installMaps(y);
        for(Rules.Plot p:ledger.plots){
            enqueueCorners(p);
            if(ledger.owners.containsKey(p.id()))enqueueWall(p);
        }
        plugin.getLogger().info("Town ready at "+x(0)+", "+z(0)+". Terrain survey and parcel markers populate in batches.");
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
    private void sign(int dx,int y,int dz,String key,String title,String detail){
        Block block=b(dx,y,dz);block.setType(Material.OAK_SIGN,false);
        Sign s=(Sign)block.getState();s.setLine(0,title);s.setLine(1,detail);s.setLine(2,"Right-click");
        s.getPersistentDataContainer().set(vendorKey,PersistentDataType.STRING,key);s.setWaxed(true);s.update(true,false);
    }
    private void installMaps(int y){
        for(int row=0;row<3;row++)for(int col=0;col<3;col++){
            int index=row*3+col;
            String key="maps."+index;
            MapView view=state.contains(key)?Bukkit.getMap(state.getInt(key)):null;
            if(view==null){view=Bukkit.createMap(world);state.set(key,view.getId());save();}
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
            Location loc=new Location(world,x(-8+col)+0.5,y+4-row+0.5,z(-9)+0.5);
            ItemFrame frame=null;
            for(Entity entity:world.getNearbyEntities(loc,0.8,0.8,0.8)){
                if(entity instanceof ItemFrame f && Objects.equals(f.getPersistentDataContainer().get(frameKey,PersistentDataType.INTEGER),index)){frame=f;break;}
            }
            if(frame==null){
                frame=world.spawn(loc,ItemFrame.class,f->{f.setFacingDirection(BlockFace.SOUTH,true);f.setFixed(true);f.getPersistentDataContainer().set(frameKey,PersistentDataType.INTEGER,index);});
            }
            frame.setItem(item,false);frame.setFixed(true);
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
        int index=mapChunk,cx=-12+index%24,cz=-12+index/24;
        mapBusy=true;
        world.getChunkAtAsync(cx,cz,true).whenComplete((chunk,error)->{
            if(!plugin.isEnabled())return;
            Bukkit.getScheduler().runTask(plugin,()->{
                try{
                    if(error!=null || chunk==null){plugin.getLogger().warning("Map chunk unavailable; retrying");return;}
                    int bx=cx*16,bz=cz*16;
                    for(int dz=0;dz<16;dz++)for(int dx=0;dx<16;dx++){
                        int wx=bx+dx,wz=bz+dz;
                        Block top=world.getHighestBlockAt(wx,wz,HeightMap.MOTION_BLOCKING);
                        pixels[(wz+192)*384+wx+192]=surface(top.getType(),top.getY());
                    }
                    mapChunk++;revision++;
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
        Sign s=(Sign)signBlock.getState();s.setLine(0,"Parcel "+p.id().replace("parcel-","").replace("plot-","L"));
        s.setLine(1,p.squareFeet()+" ft2");s.setLine(2,"X:"+x+" Z:"+z);s.setLine(3,"Boundary");
        s.setWaxed(true);s.getPersistentDataContainer().set(markerKey,PersistentDataType.STRING,p.id());s.update(true,false);
    }
    boolean unownedMarker(Block block){
        Rules.Plot p=ledger.plots.stream().filter(q->q.contains(block.getX(),block.getZ())).findFirst().orElse(null);
        if(p==null || ledger.owners.containsKey(p.id()))return false;
        if((block.getX()!=p.minX() && block.getX()!=p.maxX()) || (block.getZ()!=p.minZ() && block.getZ()!=p.maxZ()))return false;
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
