package org.pawling.economy;

import org.bukkit.Material;
import static org.bukkit.Material.*;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.type.Lantern;
import org.bukkit.block.data.type.Leaves;

/** Main Street. West-facing pedestrians see nine connected bays of the same brick block. */
final class Village {
    static final int LAND=-9, CLINIC=0, MINE=9, ARMORY=18, DINER=27, STORE=36;
    private final Town town;
    private final int floor;
    Village(Town town,int floor){this.town=town;this.floor=floor;}
    private void set(int x,int h,int z,Material m){town.put(x,floor+h,z,m);}
    private void sign(int x,int h,int z,String key,String name,String line,BlockFace face){
        town.sign(x,floor+h,z,key,name,line);
        var block=town.b(x,floor+h,z);
        var rotation=(Rotatable)block.getBlockData();
        rotation.setRotation(face);
        block.setBlockData(rotation,false);
    }
    private void hanging(int x,int h,int z){
        var lamp=(Lantern)LANTERN.createBlockData();lamp.setHanging(true);
        town.b(x,floor+h,z).setBlockData(lamp,false);
    }
    private void lamp(int x,int z){
        set(x,1,z,POLISHED_BLACKSTONE_WALL);
        for(int h=2;h<=5;h++)set(x,h,z,DARK_OAK_FENCE);
        for(int d:new int[]{-1,1}){
            set(x,5,z+d,POLISHED_BLACKSTONE_SLAB);
            hanging(x,4,z+d);
        }
    }
    private void tree(int x,int z){
        for(int h=1;h<=5;h++)set(x,h,z,OAK_LOG);
        var leaves=(Leaves)OAK_LEAVES.createBlockData();leaves.setPersistent(true);
        for(int h=4;h<=7;h++)for(int i=-2;i<=2;i++)for(int j=-2;j<=2;j++){
            if(Math.abs(i)+Math.abs(j)>(h==7?1:h==6?2:3) || i==0 && j==0 && h<6)continue;
            town.b(x+i,floor+h,z+j).setBlockData(leaves,false);
        }
    }
    private void bay(int z,Material stripe,String key,String name,Material... stock){
        for(int d=-4;d<=4;d++){
            int row=z+d,a=Math.abs(d);
            for(int x=-17;x<=-8;x++){
                set(x,0,row,BIRCH_PLANKS);
                set(x,5,row,x==-12 && a==2?SEA_LANTERN:SPRUCE_PLANKS);
                set(x,10,row,DEEPSLATE_TILES);
                for(int h=1;h<=9;h++)if(x==-17 || a==4)
                    set(x,h,row,h==5?SMOOTH_QUARTZ:BRICKS);
            }
            for(int h=1;h<=9;h++){
                boolean window=a==2 || a==3;
                Material m=h==5?SMOOTH_QUARTZ:h<=4?
                    (a<=1 && h<4?AIR:a==4?QUARTZ_PILLAR:window && h>1 && h<4?GLASS:WHITE_CONCRETE)
                    :window && h==6?SMOOTH_QUARTZ:window && (h==7 || h==8)?LIGHT_BLUE_STAINED_GLASS:BRICKS;
                set(-8,h,row,m);
            }
            set(-7,10,row,QUARTZ_SLAB);
            if(a==4 || d==0)set(-7,9,row,SMOOTH_QUARTZ_SLAB);
            if(a<4){
                Material cloth=a%2==0?WHITE_WOOL:stripe;
                set(-7,4,row,cloth);set(-6,3,row,cloth);
                if(a==3){set(-7,1,row,BRICKS);set(-7,2,row,d<0?FLOWER_POT:POTTED_POPPY);}
                set(-16,1,row,stock[(d+3)%stock.length]);
                if(a==3)set(-16,2,row,stock[0]);
            }
            // Slate roof and dormers behind a projecting white cornice.
            set(-9,11,row,DEEPSLATE_TILES);set(-10,12,row,DEEPSLATE_TILES);
            if(a<=1){set(-9,11,row,a==0?GLASS:SMOOTH_QUARTZ);set(-9,12,row,QUARTZ_SLAB);}
        }
        for(int d:new int[]{-3,-2,2,3})set(-13,1,z+d,d>0?BARREL:STRIPPED_SPRUCE_LOG);
        sign(-6,1,z-2,key,name,key.startsWith("job:")?"Join / trade":"Open",BlockFace.EAST);
        sign(-13,2,z-2,key,name,"Welcome",BlockFace.EAST);
    }
    void build(){
        for(int z=-40;z<=40;z++){
            for(int x=-18;x<=18;x++){
                if(Landscape.platform(x,z))continue;
                set(x,0,z,Math.abs(x)<=2?(z%18==0?STONE_BRICKS:ANDESITE):
                    Math.abs(x)==3?SMOOTH_STONE:x<0 || x==6?BRICKS:GRASS_BLOCK);
            }
        }
        bay(-36,GREEN_WOOL,"job:FARMER","Farm",HAY_BLOCK,COMPOSTER,CRAFTING_TABLE,MELON);
        bay(-27,ORANGE_WOOL,"job:LUMBERJACK","Sawmill",OAK_LOG,CRAFTING_TABLE,STONECUTTER,BIRCH_LOG);
        bay(-18,RED_WOOL,"job:HUNTER","Butcher",HAY_BLOCK,SMOKER,FURNACE,CRAFTING_TABLE);
        bay(LAND,CYAN_WOOL,"land","Land office",BOOKSHELF,CARTOGRAPHY_TABLE);
        bay(CLINIC,LIGHT_BLUE_WOOL,"swamp","Frost Mart",BLUE_ICE,SEA_LANTERN);
        bay(MINE,GRAY_WOOL,"job:MINER","Mining Guild",COAL_BLOCK,BLAST_FURNACE,IRON_ORE,FURNACE);
        bay(ARMORY,BLUE_WOOL,"job:WARRIOR","Armory",IRON_BLOCK,GRINDSTONE,ANVIL,SMITHING_TABLE);
        bay(DINER,YELLOW_WOOL,"diner","Valley Diner",SMOKER,BRICKS,FURNACE,CAULDRON);
        bay(STORE,RED_WOOL,"supplies","General Store",CRAFTING_TABLE,FURNACE);
        // Two window tables with benches. Keep the middle aisle open.
        for(int d:new int[]{-2,2}){
            set(-10,1,DINER+d,OAK_FENCE);set(-10,2,DINER+d,RED_CARPET);
            for(int x:new int[]{-11,-9})set(x,1,DINER+d,SPRUCE_SLAB);
            hanging(-10,4,DINER+d);
        }
        for(int d=-1;d<=1;d++){set(-8,7+d,CLINIC,RED_CONCRETE);set(-8,7,CLINIC+d,RED_CONCRETE);}
        sign(-13,2,STORE+2,"market","Sell goods","General Store",BlockFace.EAST);
        sign(-6,1,STORE+2,"market","Sell goods","General Store",BlockFace.EAST);
        sign(-13,2,CLINIC+2,"heal","+ Clinic +","Free party care",BlockFace.EAST);
        sign(-6,1,CLINIC+2,"heal","+ Clinic +","Free party care",BlockFace.EAST);
        set(-13,1,MINE+2,LODESTONE);sign(-13,2,MINE+2,"travel:mine","Mine","Travel to cave",BlockFace.EAST);
        set(-13,1,ARMORY+2,CRYING_OBSIDIAN);sign(-13,2,ARMORY+2,"travel:war","Outpost","Wilderness PvP",BlockFace.EAST);
        for(int z=-36;z<=36;z+=12){
            if(z!=STORE)lamp(-4,z);
            lamp(5,z);
            if(z<36)tree(5,z+6);
            if(z!=0){
                for(int j=2;j<=3;j++)set(5,1,z+j,SPRUCE_SLAB);
                set(5,1,z-2,BRICKS);set(5,2,z-2,POTTED_DANDELION);
            }
        }
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)set(x,0,z,IRON_BLOCK);
        set(0,1,0,BEACON);
        for(int x=4;x<=5;x++)for(int z=2;z<=3;z++)set(x,0,z,WATER);
        sign(4,1,1,"well","Spring","Use a bucket",BlockFace.WEST);
        for(int z:new int[]{-32,0,32}){
            sign(8,1,z,"rail","North ↑","Lake • Farm",BlockFace.WEST);
            sign(12,1,z,"rail","South ↓","Great Swamp",BlockFace.WEST);
        }
        // Open bandstand on the green opposite the shops.
        for(int x=16;x<=22;x++)for(int z=-3;z<=3;z++){
            int r=Math.max(Math.abs(x-19),Math.abs(z));
            if(Math.abs(x-19)+Math.abs(z)>5)continue;
            set(x,0,z,BIRCH_PLANKS);
            if(r==3 && Math.abs(x-19)+Math.abs(z)==5)for(int h=1;h<=4;h++)set(x,h,z,QUARTZ_PILLAR);
            set(x,7-r,z,r==0?SEA_LANTERN:DEEPSLATE_TILES);
        }
    }
    void vendors(){
        town.ensureVendor(-14,floor+1,CLINIC-2,"swamp","Frost Mart • Shop");
        town.ensureVendor(-14,floor+1,CLINIC+2,"heal","+ Party care +");
        town.ensureVendor(-14,floor+1,DINER-2,"diner","Valley Diner • Meals");
        town.ensureVendor(-14,floor+1,STORE+2,"market","Sell goods");
        town.ensureVendor(-14,floor+1,STORE-2,"supplies","Buy goods");
    }
}
