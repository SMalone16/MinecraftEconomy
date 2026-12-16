package org.pawling.economy;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.*;
import java.util.*;

/** Values are based on the cheapest known recipe's ingredient value per output.
 * Raw-cost relaxation uses no markup, so reversible recipe chains cannot compound labor.
 * Explicit catalog entries take priority over generated quotes. */
final class RecipeMarket {
    record Formula(Material output,int count,List<List<Material>> inputs,boolean processing){}
    static boolean allowed(Material m){
        if(m.isLegacy() || !m.isItem() || m.isAir())return false;
        String n=m.name();
        return !n.endsWith("_SPAWN_EGG") && !n.contains("COMMAND_BLOCK") && !n.contains("STRUCTURE_") &&
            !Set.of("BEDROCK","BARRIER","LIGHT","DEBUG_STICK","JIGSAW","KNOWLEDGE_BOOK","END_PORTAL_FRAME","REINFORCED_DEEPSLATE","SPAWNER","TRIAL_SPAWNER","VAULT",
                // A bare stack lacks the map id, book, potion or effect components.
                "FILLED_MAP","WRITTEN_BOOK","ENCHANTED_BOOK","POTION","SPLASH_POTION",
                "LINGERING_POTION","TIPPED_ARROW","SUSPICIOUS_STEW").contains(n);
    }
    private static List<Material> options(RecipeChoice c){
        if(c instanceof RecipeChoice.MaterialChoice mc)return mc.getChoices();
        if(c instanceof RecipeChoice.ExactChoice ec)return ec.getChoices().stream().map(ItemStack::getType).distinct().toList();
        return List.of();
    }
    static void expand(Map<Material,Long> sell,Map<Material,Market.Retail> buy){
        List<Formula> fs=new ArrayList<>();
        Iterator<Recipe> recipes=Bukkit.recipeIterator();
        while(recipes.hasNext()){
            Recipe r=recipes.next();
            ItemStack result=r.getResult();
            if(result==null || result.getAmount()<1 || !allowed(result.getType()))continue;
            List<RecipeChoice> choices=new ArrayList<>();boolean processing=false;
            if(r instanceof ShapedRecipe s){
                for(String row:s.getShape())for(char ch:row.toCharArray())if(ch!=' ')choices.add(s.getChoiceMap().get(ch));
            }else if(r instanceof ShapelessRecipe s)choices.addAll(s.getChoiceList());
            else if(r instanceof CookingRecipe<?> c){choices.add(c.getInputChoice());processing=true;}
            else if(r instanceof StonecuttingRecipe s)choices.add(s.getInputChoice());
            else if(r instanceof SmithingTransformRecipe s){choices.add(s.getTemplate());choices.add(s.getBase());choices.add(s.getAddition());}
            else continue;
            List<List<Material>> inputs=choices.stream().map(RecipeMarket::options).map(l->l.stream().filter(RecipeMarket::allowed).toList()).toList();
            if(!inputs.isEmpty() && inputs.stream().noneMatch(List::isEmpty))fs.add(new Formula(result.getType(),result.getAmount(),inputs,processing));
        }
        Set<Material> crafted=EnumSet.noneOf(Material.class),reversible=EnumSet.noneOf(Material.class);
        Map<Material,Set<Material>> one=new EnumMap<>(Material.class);
        for(Formula f:fs){crafted.add(f.output());if(f.inputs().stream().allMatch(l->l.size()==1 && l.get(0)==f.inputs().getFirst().getFirst()))one.computeIfAbsent(f.output(),k->EnumSet.noneOf(Material.class)).add(f.inputs().getFirst().getFirst());}
        for(var e:one.entrySet())for(Material in:e.getValue())if(one.getOrDefault(in,Set.of()).contains(e.getKey())){reversible.add(in);reversible.add(e.getKey());}
        Map<Material,Double> cost=new EnumMap<>(Material.class);
        sell.forEach((m,c)->{if(allowed(m))cost.put(m,(double)c);});
        // Seed natural and loot inputs, but let recipes determine crafted-only materials.
        for(Material m:Material.values())if(allowed(m) && !crafted.contains(m))cost.putIfAbsent(m,fallback(m));
        relax(fs,cost,sell.keySet());
        for(Material m:Material.values())if(allowed(m))cost.putIfAbsent(m,(double)sell.getOrDefault(m,(long)fallback(m)));
        relax(fs,cost,sell.keySet());

        for(Material m:Material.values())if(allowed(m)){
            double raw=cost.get(m);
            long base=Math.max(1,(long)Math.floor(raw));
            long value=crafted.contains(m)&&!reversible.contains(m)?Math.max(1,(long)Math.floor(raw*1.5)):base;
            value=sell.getOrDefault(m,value);
            int n=Math.min(16,m.getMaxStackSize());
            long retail=Math.max(value*2+1,(long)Math.ceil(raw*4)+4);
            sell.put(m,value);buy.putIfAbsent(m,new Market.Retail(n,retail*n));
            Market.Retail pack=buy.get(m);
            if(Job.purchase(pack.cents(),true)<=Job.sale(value,true)*pack.quantity())
                buy.put(m,new Market.Retail(pack.quantity(),(2*value+1)*pack.quantity()));
        }
    }
    private static double fallback(Material m){
        String n=m.name();
        if(n.equals("NETHERITE_SCRAP") || n.equals("ANCIENT_DEBRIS"))return 10000;
        if(n.contains("NETHER_STAR") || n.contains("ELYTRA"))return 1000000;
        // Fortune drops can yield multiple resources per purchased ore block.
        // Price the block above the highest normal harvest, not as cheap stone.
        if(n.endsWith("DIAMOND_ORE"))return 40000;
        if(n.endsWith("EMERALD_ORE"))return 40000;
        if(n.endsWith("LAPIS_ORE"))return 21600;
        if(n.endsWith("REDSTONE_ORE"))return 2800;
        if(n.endsWith("COPPER_ORE"))return 3000;
        if(n.endsWith("IRON_ORE"))return 1600;
        if(n.equals("NETHER_GOLD_ORE"))return 24000;
        if(n.endsWith("GOLD_ORE"))return 3200;
        if(n.endsWith("COAL_ORE"))return 6000;
        if(n.endsWith("QUARTZ_ORE"))return 4000;
        if(n.endsWith("_ORE"))return 2500;
        if(n.endsWith("_SMITHING_TEMPLATE"))return 70000;
        if(n.endsWith("_LOG") || n.endsWith("_WOOD"))return 300;
        if(n.endsWith("_HEAD") || n.endsWith("_SKULL"))return 10000;
        if(n.equals("LAVA_BUCKET") || n.equals("WATER_BUCKET") || n.endsWith("_BUCKET"))return 2450;
        if(n.equals("QUARTZ"))return 1000;
        if(n.contains("BUCKET"))return 15000;
        if(n.endsWith("POTION"))return 1500;
        if(m.isEdible())return 250;
        return 100;
    }
    private static void relax(List<Formula> fs,Map<Material,Double> cost,Set<Material> fixed){
        for(int pass=0;pass<80;pass++){
            boolean changed=false;
            for(Formula f:fs){
                if(fixed.contains(f.output()))continue;
                double sum=0;
                for(List<Material> choices:f.inputs()){
                    double min=Double.POSITIVE_INFINITY;
                    for(Material m:choices){
                        double v=cost.getOrDefault(m,Double.POSITIVE_INFINITY);
                        Material rem=m.getCraftingRemainingItem();
                        if(rem!=null && cost.containsKey(rem))v=Math.max(0,v-cost.get(rem));
                        min=Math.min(min,v);
                    }
                    sum+=min;
                }
                // Fuel is part of a cooking recipe's resource cost; use a modest per-item allowance.
                if(f.processing())sum+=25;
                double candidate=Math.max(1,sum/f.count());
                if(candidate+0.0001<cost.getOrDefault(f.output(),Double.POSITIVE_INFINITY)){cost.put(f.output(),candidate);changed=true;}
            }
            if(!changed)break;
        }
    }
}
