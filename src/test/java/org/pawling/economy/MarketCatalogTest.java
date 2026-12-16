package org.pawling.economy;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MarketCatalogTest {
    @Test void actualStartupCatalogHasNoDirectResaleArbitrage(){
        var catalog=new Market.Catalog();
        assertTrue(catalog.buy.size()>30);
        for(var entry:catalog.buy.entrySet()){
            var retail=entry.getValue();
            long resale=catalog.sell.getOrDefault(entry.getKey(),0L)*retail.quantity();
            assertTrue(retail.cents()>resale,entry.getKey());
        }
        assertEquals(2400L,catalog.sell.get("BRICKS").longValue());
        assertEquals(48000L,catalog.buy.get("BRICKS").cents());
        assertEquals(16,catalog.buy.get("BRICKS").quantity());
    }
    @Test void resourceAndBucketPrices(){
        var catalog=new Market.Catalog();
        assertEquals(300L,catalog.sell.get("OAK_LOG").longValue());
        assertEquals(1500L,catalog.sell.get("COAL").longValue());
        assertEquals(150L,catalog.sell.get("RAW_COPPER").longValue());
        assertEquals(400L,catalog.sell.get("RAW_IRON").longValue());
        assertEquals(10000L,catalog.sell.get("DIAMOND").longValue());
        assertEquals(2250L,catalog.sell.get("BUCKET").longValue());
    }
    @Test void tierProgressionIncludesCopperAndSmithing(){
        var catalog=new Market.Catalog();
        for(String tool:java.util.List.of("PICKAXE","SHOVEL","AXE","HOE","SWORD","SPEAR","HELMET","BOOTS","LEGGINGS","CHESTPLATE","HORSE_ARMOR","NAUTILUS_ARMOR")){
            long last=0;
            for(String tier:java.util.List.of("COPPER","IRON","GOLDEN","DIAMOND","NETHERITE")){
                String key=tier+"_"+tool;
                long price=catalog.buy.get(key).cents();
                assertTrue(price>last,key);
                assertTrue(Job.purchase(price,true)>Job.sale(catalog.sell.get(key),true),key);
                last=price;
            }
        }
        assertEquals(4836,catalog.buy.get("IRON_PICKAXE").cents());
        assertEquals(90336,catalog.buy.get("DIAMOND_PICKAXE").cents());
        assertEquals(432336,catalog.buy.get("NETHERITE_PICKAXE").cents());
    }
}
