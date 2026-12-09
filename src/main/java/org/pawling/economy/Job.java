package org.pawling.economy;

import org.bukkit.Material;
import java.util.Set;

/** One persistent profession per player. A guild trades only its relevant goods. */
enum Job {
    FARMER("Farm"), LUMBERJACK("Sawmill"), HUNTER("Butcher"), MINER("Mining Guild"), WARRIOR("Armory");
    final String hall;
    Job(String hall){this.hall=hall;}
    boolean food(Material m){
        String n=m.name();
        return m.isEdible() || n.equals("CAKE") || n.equals("MILK_BUCKET") || n.equals("EGG") || n.endsWith("_EGG");
    }
    boolean crop(Material m){
        String n=m.name();
        return Set.of("WHEAT","CARROT","POTATO","BEETROOT","BEETROOT_SEEDS","MELON","MELON_SLICE","PUMPKIN","SUGAR_CANE","APPLE","SWEET_BERRIES","GLOW_BERRIES","COCOA_BEANS","BAMBOO","KELP","DRIED_KELP","NETHER_WART","CACTUS","BREAD","COOKIE","PUMPKIN_PIE","GOLDEN_CARROT","BAKED_POTATO","BEETROOT_SOUP","MUSHROOM_STEW","BROWN_MUSHROOM","RED_MUSHROOM","TORCHFLOWER","PITCHER_PLANT","HAY_BLOCK","SUGAR").contains(n) || n.endsWith("_SEEDS");
    }
    boolean stone(Material m){
        String n=m.name();
        return n.contains("STONE") || n.contains("DEEPSLATE") || n.contains("GRANITE") || n.contains("DIORITE") || n.contains("ANDESITE") || n.contains("TUFF") || n.contains("BASALT") || n.contains("CALCITE") || n.contains("BLACKSTONE");
    }
    boolean accepts(Material m,boolean purchase){
        String n=m.name();
        return switch(this){
            case FARMER -> crop(m) || (purchase && (n.endsWith("_HOE") || n.equals("BONE_MEAL") || n.equals("WATER_BUCKET") || n.equals("COMPOSTER")));
            case LUMBERJACK -> n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_STEM") || n.endsWith("_HYPHAE") || n.endsWith("_PLANKS") || n.endsWith("_SAPLING") || n.endsWith("_PROPAGULE") || n.endsWith("_LEAVES") || n.endsWith("_AXE") || n.equals("STICK") || n.equals("CRAFTING_TABLE");
            case HUNTER -> food(m) || n.equals("LEATHER") || n.equals("FEATHER") || (purchase && (n.equals("BOW") || n.equals("CROSSBOW") || n.endsWith("ARROW")));
            case MINER -> stone(m) || n.endsWith("_ORE") || n.endsWith("_INGOT") || n.startsWith("RAW_") || n.endsWith("_NUGGET") || Set.of("DIAMOND","EMERALD","COAL","CHARCOAL","REDSTONE","LAPIS_LAZULI","QUARTZ","AMETHYST_SHARD").contains(n) || (purchase && (n.endsWith("_PICKAXE") || n.equals("FURNACE") || n.equals("BLAST_FURNACE") || n.equals("LAVA_BUCKET") || n.equals("TORCH")));
            case WARRIOR -> n.endsWith("_SWORD") || n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE") || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS") || n.endsWith("POTION") || n.endsWith("ARROW") || Set.of("SHIELD","BOW","CROSSBOW","TRIDENT","MACE","GRINDSTONE","BREEZE_ROD","BLAZE_ROD","ROTTEN_FLESH","SPIDER_EYE","GUNPOWDER","BONE","ENDER_PEARL","STRING").contains(n);
        };
    }
    static long sale(long price,boolean guild){return guild?price+price/5:price;}
    static long purchase(long price,boolean guild){return guild?price-price/5:price;}
}
