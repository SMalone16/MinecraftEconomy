package org.pawling.economy;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.*;
import org.bukkit.*;
import org.bukkit.scheduler.BukkitRunnable;

/** Closest horizontal column first, then the highest usable cave floor.
 * Yield between columns and never synchronously generate distant terrain. */
final class CaveSearch extends BukkitRunnable {
    private record Offset(int x,int z){
        int distance(){return x*x+z*z;}
    }
    private static final List<Offset> COLUMNS=new ArrayList<>();
    static {
        for(int x=-64;x<=64;x++)for(int z=-64;z<=64;z++){
            Offset o=new Offset(x,z);
            if(o.distance()<=64*64)COLUMNS.add(o);
        }
        COLUMNS.sort(Comparator.comparingInt(Offset::distance));
    }
    private final Town town;
    private final World world;
    private final int startX,startZ;
    private final Predicate<Location> permitted;
    private final BooleanSupplier present;
    private final Consumer<Location> finish;
    private int cursor,ticks;
    private CompletableFuture<Chunk> pending;

    CaveSearch(Town town,World world,int x,int z,Predicate<Location> permitted,
               BooleanSupplier present,Consumer<Location> finish){
        this.town=town;this.world=world;startX=x;startZ=z;
        this.permitted=permitted;this.present=present;this.finish=finish;
    }
    private void complete(Location result){cancel();finish.accept(result);}
    @Override public void run(){
        if(!present.getAsBoolean() || ++ticks>400){complete(null);return;}
        if(pending!=null){
            if(!pending.isDone())return;
            if(pending.isCompletedExceptionally() || pending.getNow(null)==null){complete(null);return;}
            pending=null;
        }
        long until=System.nanoTime()+750_000;
        do {
            if(cursor==COLUMNS.size()){complete(null);return;}
            Offset o=COLUMNS.get(cursor);
            int x=startX+o.x(),z=startZ+o.z();
            if(!permitted.test(new Location(world,x,town.floor(),z))){cursor++;continue;}
            if(!world.isChunkLoaded(x>>4,z>>4)){
                pending=world.getChunkAtAsync(x>>4,z>>4,true);
                return;
            }
            cursor++;
            int top=Math.min(town.floor()-10,world.getHighestBlockYAt(x,z)-4);
            for(int y=top;y>world.getMinHeight();y--){
                if(!world.getBlockAt(x,y,z).getType().isAir())continue;
                Material base=world.getBlockAt(x,y-1,z).getType();
                if(base!=Material.STONE && base!=Material.DEEPSLATE)continue;
                if(!world.getBlockAt(x,y+1,z).getType().isAir())continue;
                if(world.getBlockAt(x,y,z).getLightFromSky()!=0)continue;
                Location target=new Location(world,x+0.5,y,z+0.5);
                if(!world.getWorldBorder().isInside(target) || !room(x,y,z))continue;
                complete(target);return;
            }
        } while(System.nanoTime()<until);
    }
    private boolean room(int x,int y,int z){
        boolean exit=false;
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++){
            if(!world.isChunkLoaded((x+dx)>>4,(z+dz)>>4))return false;
            for(int h=-1;h<2;h++){
                Material m=world.getBlockAt(x+dx,y+h,z+dz).getType();
                if(m==Material.LAVA || m==Material.FIRE || m==Material.MAGMA_BLOCK || m==Material.CAMPFIRE)return false;
            }
            if(Math.abs(dx)+Math.abs(dz)==1 && world.getBlockAt(x+dx,y,z+dz).getType().isAir()
                && world.getBlockAt(x+dx,y+1,z+dz).getType().isAir()
                && world.getBlockAt(x+dx,y-1,z+dz).getType().isSolid())exit=true;
        }
        return exit;
    }
}
