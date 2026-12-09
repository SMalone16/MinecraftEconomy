package org.pawling.economy;

import org.bukkit.Material;
import java.util.*;

/** Curated cost model in cents. No value is assigned to reversible compression recipes. */
final class Market {
    record Retail(int quantity,long cents){}
    final Map<Material,Long> sell=new LinkedHashMap<>();
    final Map<Material,Retail> buy=new LinkedHashMap<>();
    Market(){
        Catalog catalog=new Catalog();
        catalog.sell.forEach((name,cents)->{
            Material mat=Material.matchMaterial(name);
            if(mat!=null && mat.isItem())sell.put(mat,cents);
        });
        catalog.buy.forEach((name,pack)->{
            Material mat=Material.matchMaterial(name);
            if(mat!=null && mat.isItem()){
                if(pack.quantity()>mat.getMaxStackSize())
                    throw new IllegalArgumentException("Retail pack exceeds stack size: "+name);
                buy.put(mat,pack);
            }
        });
        RecipeMarket.expand(sell,buy);
    }
    // Pure arithmetic/catalog construction; no server or registries required.
    static final class Catalog {
        final Map<String,Long> sell=new LinkedHashMap<>();
        final Map<String,Retail> buy=new LinkedHashMap<>();
        Catalog(){
        for(String wood:List.of("OAK","SPRUCE","BIRCH","JUNGLE","ACACIA","DARK_OAK","MANGROVE","CHERRY","PALE_OAK")){
            price(wood+"_LOG",300); price(wood+"_PLANKS",112);
        }
        price("COAL",1500);price("RAW_COPPER",1000);price("RAW_IRON",2500);
        price("COPPER_INGOT",1500);price("IRON_INGOT",3000);price("DIAMOND",500000);
        price("RAW_GOLD",3500);price("GOLD_INGOT",4000);price("REDSTONE",350);price("LAPIS_LAZULI",600);
        price("EMERALD",10000);price("CHARCOAL",500);price("COBBLESTONE",100);price("STONE",250);
        price("SAND",150);price("GLASS",400);price("CLAY_BALL",150);price("BRICK",400);
        price("APPLE",300);price("CARROT",150);price("POTATO",150);price("WHEAT",150);price("BEETROOT",150);
        price("MELON_SLICE",100);price("SWEET_BERRIES",100);price("PUMPKIN",300);price("SUGAR_CANE",100);
        price("LEATHER",500);price("BEEF",300);price("PORKCHOP",300);price("CHICKEN",250);price("MUTTON",300);price("RABBIT",300);
        for(String meat:List.of("BEEF","PORKCHOP","CHICKEN","MUTTON","RABBIT")) crafted("COOKED_"+meat,sell.get(meat)+188,1);
        crafted("STICK",224,4);crafted("CRAFTING_TABLE",448,1);crafted("FURNACE",800,1);
        crafted("CHEST",896,1);crafted("BREAD",450,1);crafted("BUCKET",9000,1);
        crafted("TORCH",sell.get("CHARCOAL")+sell.get("STICK"),4);crafted("BRICKS",1600,1);
        crafted("OAK_FENCE",4*112+2*sell.get("STICK"),3);
        crafted("OAK_DOOR",6*112,3);crafted("LADDER",7*sell.get("STICK"),3);
        crafted("BOW",3*sell.get("STICK")+3*300,1);price("STRING",300);
        price("FLINT",200);price("FEATHER",100);crafted("ARROW",200+100+sell.get("STICK"),4);
        for(String tier:List.of("WOODEN","STONE","IRON","GOLDEN","DIAMOND")){
            long unit=switch(tier){case "WOODEN"->112;case "STONE"->100;case "IRON"->3000;case "GOLDEN"->4000;default->500000;};
            for(String type:List.of("SWORD","PICKAXE","AXE","SHOVEL","HOE")){
                int n=switch(type){case "SHOVEL"->1;case "SWORD","HOE"->2;default->3;};
                String name=tier+"_"+type;
                crafted(name,unit*n+sell.get("STICK")*(type.equals("SWORD")?1:2),1);
                retail(name,1,Math.max(sell.get(name)*2,600));
            }
        }
        for(String tier:List.of("LEATHER","IRON","GOLDEN","DIAMOND")){
            long unit=switch(tier){case "LEATHER"->500;case "IRON"->3000;case "GOLDEN"->4000;default->500000;};
            for(String part:List.of("HELMET","CHESTPLATE","LEGGINGS","BOOTS")){
                int n=switch(part){case "HELMET"->5;case "CHESTPLATE"->8;case "LEGGINGS"->7;default->4;};
                String name=tier+"_"+part;crafted(name,unit*n,1);retail(name,1,sell.get(name)*2);
            }
        }
        // Inputs used in profitable crafting are harvested rather than sold cheaply.
        // These retail prices include substantial margin above their downstream resale values.
        retail("OAK_PLANKS",16,4800);retail("COBBLESTONE",16,6400);retail("GLASS",16,12000);
        retail("BRICKS",16,48000);retail("OAK_FENCE",8,4000);retail("TORCH",16,16000);
        retail("BUCKET",1,27000);retail("BOW",1,4000);retail("ARROW",16,4000);
        retail("BREAD",8,12000);retail("CRAFTING_TABLE",1,1500);retail("FURNACE",1,3000);
        retail("CHEST",1,3500);retail("OAK_DOOR",3,3000);retail("LADDER",12,5000);
    }
        private void price(String name,long cents){if(cents<=0)throw new IllegalArgumentException("Bad sale price "+name);sell.put(name,cents);}
        private void crafted(String name,long cost,int output){price(name,Rules.labor(cost)/output);}
        private void retail(String name,int n,long cents){
            long resale=Math.multiplyExact(sell.getOrDefault(name,0L),n);
            if(n<1 || cents<=resale) throw new IllegalArgumentException("Bad retail "+name+": purchase "+Rules.money(cents)+" <= resale "+Rules.money(resale));
            buy.put(name,new Retail(n,cents));
        }
    }
}
