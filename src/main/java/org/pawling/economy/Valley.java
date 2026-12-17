package org.pawling.economy;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Biome;
import org.bukkit.generator.*;
import org.bukkit.block.data.*;
import org.bukkit.block.data.type.Farmland;
import org.bukkit.block.data.type.RedstoneRail;
import static java.lang.Math.*;
import static org.pawling.economy.FieldGuide.*;
import static org.pawling.economy.FieldGuide.Habitat.*;

/** Pure column functions. No Bukkit world access from generation workers. */
final class Valley extends ChunkGenerator {
    private static final List<Rules.Plot> LOTS=Rules.parcels(0,0,List.of());
    private static int distanceToDeed(int x,int z){
        int min=99;
        if(abs(x)<=145 && abs(z)<=140)for(var plot:LOTS)
            min=min(min,max(abs(plot.x()-x),abs(plot.z()-z)));
        return min;
    }
    @Override public Location getFixedSpawnLocation(World w,Random random){return new Location(w,.5,67,.5);}
    @Override public BiomeProvider getDefaultBiomeProvider(WorldInfo info){
        return new BiomeProvider(){
            public List<Biome> getBiomes(WorldInfo i){
                return List.of(Biome.SWAMP,Biome.FOREST,Biome.RIVER,Biome.MEADOW,Biome.STONY_PEAKS);
            }
            public Biome getBiome(WorldInfo i,int x,int y,int z){
                return switch(habitat(x,z)){
                    case BROOK,POND->Biome.RIVER;
                    case RIDGE->Biome.STONY_PEAKS;
                    case MEADOW->Biome.MEADOW;
                    case FLOOD,UPLAND->Biome.FOREST;
                    default->Biome.SWAMP;
                };
            }
        };
    }
    static int height(int x,int z,Habitat h){
        double r=ripple(x,z),d=channel(x,z);
        if(max(abs(x),abs(z))<=18)return 66;
        double y=switch(h){
            case BROOK->60+d*.65;
            case FLOOD->64+(d-6)*.25;
            case POND->64-(r-1.28)*7;
            case VERNAL->64+(r+1.46)*5;
            case MARSH->65-(r-.83)*7;
            case MAPLE->65+(r+.7)*3.5;
            case SHRUB->65.5+sin(x*.14)*.8;
            case RIDGE->66+min(24,(abs(x+16*sin(z*.023))-155)*.45)*max(0,-sin(abs(x+16*sin(z*.023))*.036+z*.009)-.18);
            case UPLAND->67+3*sin(x*.045)*cos(z*.05);
            case MEADOW->66+r;
        };
        // Raise a dry landing for each chest, including pond-side lots.
        int distance=distanceToDeed(x,z);
        return max(Landscape.shape(x,z,(int)floor(y)),65-distance);
    }
    @Override public int getBaseHeight(WorldInfo w,Random random,int x,int z,HeightMap map){
        return max(63,height(x,z,habitat(x,z)))+1;
    }
    @Override public void generateNoise(WorldInfo info,Random rng,int cx,int cz,ChunkData c){
        int low=c.getMinHeight();
        c.setRegion(0,low,0,16,low+2,16,Material.BEDROCK);
        c.setRegion(0,low+2,0,16,0,16,Material.DEEPSLATE);
        for(int i=0;i<16;i++)for(int j=0;j<16;j++){
            int x=cx*16+i,z=cz*16+j;
            Habitat h=habitat(x,z);
            int y=height(x,z,h);
            c.setRegion(i,0,j,i+1,y-3,j+1,Material.STONE);
            c.setRegion(i,y-3,j,i+1,y,j+1,h==RIDGE?Material.ANDESITE:Material.DIRT);
            c.setBlock(i,y,j,h==RIDGE?Material.STONE:y<64?h==BROOK?Material.GRAVEL:Material.CLAY:
                (h==MAPLE || h==SHRUB || h==MARSH) && rng.nextBoolean()?Material.MUD:Material.GRASS_BLOCK);
            if(y<63)c.setRegion(i,y+1,j,i+1,64,j+1,Material.WATER);
            // Meandering galleries at multiple depths leave a solid roof below water.
            for(int k=0;k<4;k++){
                double a=x*.059+k*7,b=z*.053-k*5;
                double wall=abs(sin(a)+cos(b)+sin((a+b)*.38));
                if(wall>.49)continue;
                int floor=(int)(42-26*k+7*cos(a*.55)*sin(b*.7));
                c.setRegion(i,floor,j,i+1,floor+3+(int)(7*(.5-wall)),j+1,Material.AIR);
            }
        }
        for(int v=0;v<104;v++){
            int x=rng.nextInt(16),y=low+3+rng.nextInt(116),z=rng.nextInt(16);
            Material ore=y<0?switch(rng.nextInt(24)){
                case 0->Material.DEEPSLATE_DIAMOND_ORE;
                case 1,2,3->Material.DEEPSLATE_GOLD_ORE;
                case 4,5->Material.DEEPSLATE_LAPIS_ORE;
                case 6,7,8,9,10->Material.DEEPSLATE_REDSTONE_ORE;
                default->Material.DEEPSLATE_IRON_ORE;
            }:switch(rng.nextInt(8)){
                case 0,1,2->Material.COPPER_ORE;
                case 3,4->Material.IRON_ORE;
                case 5->Material.REDSTONE_ORE;
                default->Material.COAL_ORE;
            };
            for(int n=0;n<5;n++){
                if(y<low+2)break;
                if(c.getType(x,y,z)==Material.STONE || c.getType(x,y,z)==Material.DEEPSLATE)c.setBlock(x,y,z,ore);
                x=max(0,min(15,x+rng.nextInt(3)-1));z=max(0,min(15,z+rng.nextInt(3)-1));y+=rng.nextInt(3)-1;
            }
        }
    }
    @Override public void generateSurface(WorldInfo info,Random rng,int cx,int cz,ChunkData c){
        for(int i=0;i<16;i++)for(int j=0;j<16;j++){
            int x=cx*16+i,z=cz*16+j;
            if(Landscape.platform(x,z)){
                boolean track=(x==Landscape.NORTH || x==Landscape.SOUTH) && abs(z)<=Landscape.END;
                c.setBlock(i,66,j,track?Material.REDSTONE_BLOCK:x==7 || x==15?Material.BRICKS:Material.SMOOTH_STONE);
                if(track){
                    var rail=(RedstoneRail)Material.POWERED_RAIL.createBlockData();
                    rail.setShape(Rail.Shape.NORTH_SOUTH);rail.setPowered(true);
                    c.setBlock(i,67,j,rail);
                }else if((x==9 || x==13) && abs(z)==Landscape.END+1)c.setBlock(i,67,j,Material.STONE_BRICKS);
                else if(x==11 && abs(z)>41 && z%14==0){
                    c.setRegion(i,67,j,i+1,70,j+1,Material.DARK_OAK_FENCE);
                    c.setBlock(i,70,j,Material.LANTERN);
                }
                continue;
            }
            if(Landscape.town(x,z) || distanceToDeed(x,z)<=4)continue;
            if(Landscape.field(x,z)){
                int u=x<10?x+31:x-18,v=z+95;
                if(v%12==0 || u%9==0)c.setBlock(i,66,j,Material.DIRT_PATH);
                else if(u%9==4)c.setBlock(i,66,j,Material.WATER);
                else {
                    var soil=(Farmland)Material.FARMLAND.createBlockData();soil.setMoisture(7);
                    var crop=(Ageable)(v/12%2==0?Material.WHEAT:Material.CARROTS).createBlockData();
                    crop.setAge(crop.getMaximumAge());
                    c.setBlock(i,66,j,soil);c.setBlock(i,67,j,crop);
                }
                continue;
            }
            Habitat h=habitat(x,z);
            int y=height(x,z,h)+1;
            int roll=rng.nextInt(100);
            if(y<=63){
                if(h!=BROOK && roll<10)c.setBlock(i,64,j,Material.LILY_PAD);
                continue;
            }
            if(h==RIDGE){
                if(y>=103)c.setBlock(i,y-1,j,Material.SNOW_BLOCK);
                else if(roll<15)c.setBlock(i,y-1,j,Material.MOSSY_COBBLESTONE);
                else if(y<87)c.setBlock(i,y-1,j,Material.GRASS_BLOCK);
                if(y>=87 || roll>6)continue;
            }
            boolean forest=h==RIDGE || h==MAPLE || h==UPLAND || h==FLOOD;
            if(i>=2 && j>=2 && i<=13 && j<=13 && roll<(forest?6:h==SHRUB?8:0)){
                int high=h==SHRUB?1:rng.nextInt(3)+4;
                boolean birch=h==UPLAND && rng.nextBoolean();
                c.setRegion(i,y,j,i+1,y+high,j+1,birch?Material.BIRCH_LOG:Material.OAK_LOG);
                for(int dy=-1;dy<=1;dy++){
                    int radius=dy==1||h==SHRUB?1:2;
                    for(int a=-radius;a<=radius;a++)for(int b=-radius;b<=radius;b++){
                        if(Landscape.platform(x+a,z+b) || Landscape.field(x+a,z+b) || Landscape.town(x+a,z+b) || abs(a)+abs(b)>radius+1 || !c.getType(i+a,y+high+dy,j+b).isAir())continue;
                        Material leaf=h==MAPLE && rng.nextInt(5)==0?Material.CHERRY_LEAVES:birch?Material.BIRCH_LEAVES:Material.OAK_LEAVES;
                        c.setBlock(i+a,y+high+dy,j+b,leaf);
                    }
                }
            }else if(roll<30 && c.getType(i,y-1,j)==Material.GRASS_BLOCK && c.getType(i,y,j).isAir()){
                Material plant=forest?Material.FERN:h==MEADOW && roll<10?
                    List.of(Material.DANDELION,Material.OXEYE_DAISY,Material.CORNFLOWER,Material.POPPY).get(roll%4):Material.SHORT_GRASS;
                c.setBlock(i,y,j,plant);
            }
        }
    }
}
