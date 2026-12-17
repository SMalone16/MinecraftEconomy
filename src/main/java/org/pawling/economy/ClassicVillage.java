package org.pawling.economy;

import org.bukkit.Material;
import static org.bukkit.Material.*;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.type.Farmland;

/** Fresh-world commons. All coordinates are relative to the survey monument. */
final class ClassicVillage {
    private final Town town;
    private final int floor;
    ClassicVillage(Town town,int floor){this.town=town;this.floor=floor;}
    private void set(int x,int h,int z,Material m){town.put(x,floor+h,z,m);}
    private void label(int x,int h,int z,String key,String name,String line,boolean north){
        town.sign(x,floor+h,z,key,name,line);
        if(north){
            var block=town.b(x,floor+h,z);
            var rotation=(Rotatable)block.getBlockData();
            rotation.setRotation(BlockFace.NORTH);
            block.setBlockData(rotation,false);
        }
    }
    private void house(int left,int right,int back,int front,Material wall,Material roof){
        int mid=Math.floorDiv(left+right,2),direction=Integer.signum(front-back);
        for(int x=left;x<=right;x++)for(int z=back;;z+=direction){
            boolean edge=x==left || x==right, end=z==front || z==back;
            boolean door=z==front && Math.abs(x-mid)<=1;
            set(x,0,z,door?POLISHED_ANDESITE:BIRCH_PLANKS);
            if(edge || end)for(int h=1;h<=4;h++){
                boolean glass=(edge || z==front) && (h==2 || h==3);
                set(x,h,z,edge && end?STRIPPED_SPRUCE_LOG:door && h<4?AIR:glass?GLASS:wall);
            }
            set(x,5,z,Math.abs(x-mid)==2 && Math.abs(z-front)==3?SEA_LANTERN:roof);
            if(edge || end)set(x,6,z,roof);
            if(z==front)break;
        }
        for(int x:new int[]{left+1,right-1})set(x,1,front+direction,LANTERN);
    }
    private void guild(int left,int right,int back,int front,Job job,Material wall,Material roof,Material... stock){
        house(left,right,back,front,wall,roof);
        int d=Integer.signum(front-back),mid=Math.floorDiv(left+right,2);
        for(int x=left+1;x<right;x++){
            set(x,1,back+d,stock[(x-left-1)%stock.length]);
            if(x==left+1 || x==right-1)set(x,2,back+d,stock[0]);
        }
        for(int i=2;i<=4;i++)set(right-1,1,front-i*d,i==3?BARREL:SPRUCE_SLAB);
        set(right-1,2,front-3*d,LANTERN);
        set(left+1,1,front-2*d,STRIPPED_OAK_LOG);
        label(left+1,2,front-2*d,"job:"+job.name(),job.hall,"Join / trade",d<0);
        label(mid-1,1,front+d,"job:"+job.name(),job.hall,"Join / trade",d<0);
    }
    void build(){
        for(int x=-18;x<=18;x++)for(int z=-18;z<=18;z++){
            int a=Math.abs(x),b=Math.abs(z);
            Material m=a<=2 || b<=2 || b==6 || a==7?SMOOTH_STONE:a<=7 && b<=6?
                (a+b)%4==0?POLISHED_ANDESITE:STONE_BRICKS:GRASS_BLOCK;
            set(x,0,z,m);
        }
        for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)set(x,0,z,IRON_BLOCK);
        set(0,1,0,BEACON);
        for(int x:new int[]{-7,7})for(int z:new int[]{-6,6}){
            set(x,1,z,STONE_BRICKS);set(x,2,z,SPRUCE_FENCE);set(x,3,z,LANTERN);
            for(int a:new int[]{-1,1})set(x+a,1,z,OAK_LEAVES);
        }
        for(int x=-4;x<=-3;x++)for(int z=6;z<=7;z++)set(x,0,z,WATER);
        label(-4,1,5,"well","Spring","Use a bucket",true);
        house(-16,-6,-16,-8,SMOOTH_SANDSTONE,DARK_OAK_PLANKS);
        for(int z=-15;z<=-11;z++){
            set(-15,1,z,BOOKSHELF);set(-15,2,z,BOOKSHELF);
            set(-7,1,z,z==-13?CARTOGRAPHY_TABLE:SPRUCE_SLAB);
        }
        for(int x=-14;x<=-12;x++)set(x,1,-11,SPRUCE_PLANKS);
        label(-13,2,-11,"land","Land office","View deeds",false);
        label(-12,1,-7,"land","Land office","Town map",false);
        house(6,16,-16,-8,BRICKS,SPRUCE_PLANKS);
        for(int x=7;x<=15;x++){
            set(x,1,-15,x%2==0?CRAFTING_TABLE:FURNACE);
            if(Math.abs(x-11)>1)set(x,1,-11,BARREL);
        }
        label(9,2,-11,"market","Sell goods","General store",false);
        label(13,2,-11,"supplies","Buy goods","Goods & tonics",false);
        label(10,1,-7,"supplies","General store","Buy / sell",false);
        clinic();
        guild(-16,-9,-4,4,Job.LUMBERJACK,SPRUCE_PLANKS,OAK_LOG,OAK_LOG,CRAFTING_TABLE,STONECUTTER,BIRCH_LOG);
        guild(9,16,-4,4,Job.HUNTER,MUD_BRICKS,RED_TERRACOTTA,HAY_BLOCK,SMOKER,FURNACE,CRAFTING_TABLE);
        guild(-16,-9,16,8,Job.FARMER,OAK_PLANKS,MOSS_BLOCK,HAY_BLOCK,COMPOSTER,CRAFTING_TABLE,MELON);
        guild(-6,0,16,8,Job.MINER,STONE_BRICKS,DEEPSLATE_TILES,COAL_BLOCK,BLAST_FURNACE,IRON_ORE,FURNACE);
        guild(8,16,16,8,Job.WARRIOR,POLISHED_ANDESITE,OXIDIZED_COPPER,IRON_BLOCK,GRINDSTONE,ANVIL,SMITHING_TABLE);
        set(-3,1,13,LODESTONE);label(-3,2,13,"travel:mine","Miner","Cave • /spawn",true);
        set(12,1,13,CRYING_OBSIDIAN);label(12,2,13,"travel:war","Warrior","Outpost • PvP",true);
        for(int x=2;x<=6;x++)for(int z=10;z<=14;z++){
            if(x==4 && z==12){set(x,0,z,WATER);continue;}
            var soil=(Farmland)FARMLAND.createBlockData();soil.setMoisture(soil.getMaximumMoisture());
            town.b(x,floor,z).setBlockData(soil,false);
            var crop=(Ageable)WHEAT.createBlockData();crop.setAge(crop.getMaximumAge());
            town.b(x,floor+1,z).setBlockData(crop,false);
        }
    }
    private void clinic(){
        house(-4,4,-16,-8,WHITE_CONCRETE,SMOOTH_QUARTZ);
        for(int x=-4;x<=4;x++){
            set(x,4,-8,GREEN_CONCRETE);set(x,5,-8,ORANGE_CONCRETE);set(x,6,-8,RED_CONCRETE);
            set(x,4,-7,x%2==0?SEA_LANTERN:WHITE_CONCRETE);
        }
        for(int x=-3;x<=3;x++){
            set(x,1,-12,x>0?SEA_LANTERN:SMOOTH_QUARTZ);
            set(x,0,-11,x>0?PINK_CONCRETE:CYAN_CONCRETE);
            set(x,1,-15,SMOOTH_QUARTZ);
            if(x<=0)set(x,2,-15,x%2==0?BLUE_ICE:RED_STAINED_GLASS);
        }
        for(int i=-1;i<=1;i++){set(2+i,3,-16,RED_CONCRETE);set(2,3+i,-16,RED_CONCRETE);}
        label(-2,2,-12,"swamp","Frost Mart","Balls & ice",false);
        label(2,2,-12,"heal","+ Heal party +","Free care",false);
        label(-1,1,-7,"swamp","Frost Mart","Balls & ice",false);
        label(1,1,-7,"clinic","+ Clinic +","Heal inside",false);
    }
    void vendors(){
        town.ensureVendor(-2,floor+1,-13,"swamp","Frost Mart • Shop");
        town.ensureVendor(2,floor+1,-13,"heal","+ Party care +");
        town.ensureVendor(8,floor+1,-12,"market","Sell goods");
        town.ensureVendor(14,floor+1,-12,"supplies","Buy goods");
    }
}
