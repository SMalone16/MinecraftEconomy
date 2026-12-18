package org.pawling.economy;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import net.kyori.adventure.text.Component;
import static org.pawling.economy.CollectionBook.Pet;

/** Ender chest is only a physical doorway. Its personal vanilla inventory is never opened. */
final class Sanctuary implements Listener {
    final Swamp game;
    final NamespacedKey key;
    Sanctuary(Swamp game){this.game=game;key=new NamespacedKey(game.plugin,"sanctuary");}
    String plot(Block b){
        return b.getType()==Material.ENDER_CHEST && b.getState() instanceof EnderChest chest?
            chest.getPersistentDataContainer().get(key,PersistentDataType.STRING):null;
    }
    void furnish(Rules.Plot lot){
        int x=lot.x(),z=lot.z();
        for(int y=game.world.getMinHeight();y<game.world.getMaxHeight();y++)
            if(lot.id().equals(plot(game.world.getBlockAt(x,y,z))))return;
        int y=game.world.getHighestBlockYAt(x,z,HeightMap.MOTION_BLOCKING)+1;
        if(y>=game.world.getMaxHeight()-1)return;
        Block b=game.world.getBlockAt(x,y,z);
        while(!b.getType().isAir() && b.getY()<game.world.getMaxHeight()-2)b=b.getRelative(BlockFace.UP);
        if(!b.getType().isAir())return;
        b.setType(Material.ENDER_CHEST,false);
        EnderChest chest=(EnderChest)b.getState();
        chest.getPersistentDataContainer().set(key,PersistentDataType.STRING,lot.id());chest.update();
    }
    boolean access(Player p,Block door){
        if(door==null)return true;
        if(!p.getWorld().equals(door.getWorld()) || p.getLocation().distanceSquared(door.getLocation())>49)return false;
        String id=plot(door);
        return id!=null && p.getUniqueId().equals(game.ledger.owners.get(id));
    }
    @EventHandler(priority=EventPriority.LOWEST) public void door(PlayerInteractEvent e){
        if(e.getAction()!=Action.RIGHT_CLICK_BLOCK || e.getClickedBlock()==null || plot(e.getClickedBlock())==null)return;
        e.setCancelled(true);
        if(e.getHand()!=EquipmentSlot.HAND)return;
        if(!access(e.getPlayer(),e.getClickedBlock())){e.getPlayer().sendMessage("Only the deed holder can open this sanctuary.");return;}
        open(e.getPlayer(),e.getClickedBlock(),0);
    }
    @EventHandler(priority=EventPriority.LOWEST) public void protect(BlockBreakEvent e){if(plot(e.getBlock())!=null)e.setCancelled(true);}
    ItemStack tonic(int hp){
        ItemStack item=game.plugin.item(Material.POTION,"§dSwamp tonic +"+hp,List.of("§fUse in P • living creatures only","§7$"+hp/2+" per bottle"));
        item.editMeta(m->m.getPersistentDataContainer().set(game.tonic,PersistentDataType.INTEGER,hp));
        return item;
    }
    @EventHandler public void drink(PlayerItemConsumeEvent e){
        if(e.getItem().getPersistentDataContainer().has(game.tonic)){e.setCancelled(true);e.getPlayer().sendMessage("Press P to heal a creature.");}
    }
    static final class Menu implements InventoryHolder{
        final UUID owner;final Block door;final Inventory inv;
        final Map<Integer,Runnable> actions=new HashMap<>();
        Menu(Player p,Block door){
            owner=p.getUniqueId();this.door=door;
            inv=Bukkit.createInventory(this,door==null?36:54,Component.text(door==null?"Great Swamp • Party":"Sanctuary • Shared across deeds"));
        }
        public Inventory getInventory(){return inv;}
        void button(int slot,ItemStack icon,Runnable action){inv.setItem(slot,icon);actions.put(slot,action);}
    }
    ItemStack card(Pet pet,String action){
        FieldGuide s=game.guide.get(pet.species());
        Material icon=s.aquatic()?Material.TROPICAL_FISH:s.flying()?Material.FEATHER:s.mount()?Material.SADDLE:Material.MOSS_BLOCK;
        return game.plugin.item(icon,"§a"+s.name()+" Lv "+pet.level()+" §f"+(int)Math.ceil(pet.hp())+"/"+s.hp()+" HP",
            List.of("§b"+s.rarity()+" • "+s.home().title,"§f"+s.note(),"§e"+s.move()+" • "+s.power()+" / "+s.effect(),
                "§6Every third • "+s.charged()+" "+s.fraction(),"§f"+action));
    }
    void open(Player p,Block door,int page){
        UUID id=p.getUniqueId();
        if(!game.plugin.active(p) || !access(p,door) || game.locked.contains(id))return;
        var b=game.out.get(id);if(b!=null)game.sync(b);
        Menu m=new Menu(p,door);
        var all=game.book.get(id);
        int slot=0;
        for(Pet pet:all){
            if(pet.stored())continue;
            boolean active=b!=null && b.tag.equals(pet.tag());
            if(door!=null){
                m.button(slot++,card(pet,"Store here"),()->transfer(p,door,page,pet));
                continue;
            }
            int col=1+3*slot++;
            m.button(col,card(pet,active?"Recall":"Send out"),()->{
                if(game.book.get(id).contains(pet)){p.closeInventory();game.call(p,pet);}
            });
            for(int amount:new int[]{30,80}){
                m.button(col+(amount==30?9:18),tonic(amount),()->heal(p,pet,amount));
            }
            if(active && b.s.mount()){
                m.button(col+27,game.plugin.item(Material.SADDLE,b.ridden()?"Dismount":"Ride • "+b.s.motion(),
                    List.of("WASD • Space to jump or rise","Look to steer • Ctrl descends • Shift exits")),()->{
                        mount(p,b);
                    });
            }
        }
        if(door==null){
            for(int i=slot;i<3;i++)m.inv.setItem(1+i*3,game.plugin.item(Material.SNOWBALL,"Empty • "+(i+1)+"/3",
                List.of("Redstone dust + one ingot or diamond","Copper 45% • Iron 65% • Gold 85%","Diamond 100% • full HP common","Throw at a wild creature.")));
            m.inv.setItem(35,game.plugin.item(Material.BOOK,"Field notes",List.of("Click a companion, then aim and click.","PvP only in wilderness • 0 HP is final.","Buy tonics at General Store.","Store creatures at your deed's center.")));
        }else{
            List<Pet> saved=all.stream().filter(Pet::stored).sorted(java.util.Comparator.comparing(Pet::species)).toList();
            int index=Math.min(page,Math.max(0,(saved.size()-1)/36));
            for(int i=index*36;i<Math.min(saved.size(),index*36+36);i++){
                Pet pet=saved.get(i);m.button(9+i%36,card(pet,"Take into party"),()->transfer(p,door,index,pet));
            }
            if(index>0)m.button(45,new ItemStack(Material.ARROW),()->open(p,door,index-1));
            if((index+1)*36<saved.size())m.button(53,new ItemStack(Material.ARROW),()->open(p,door,index+1));
            m.inv.setItem(49,game.plugin.item(Material.BOOK,"Stored • "+saved.size(),List.of("Top row deposits • lower rows withdraw","3 per form • page "+(index+1))));
        }
        p.openInventory(m.inv);
    }
    void mount(Player p,Swamp.Body b){
        if(game.out.get(p.getUniqueId())!=b)return;
        p.closeInventory();
        if(b.ridden()){p.leaveVehicle();return;}
        if(p.isInsideVehicle() || p.getLocation().distanceSquared(b.pos())>36 || !p.hasLineOfSight(b.mob)){p.sendMessage("Move closer to your companion first.");return;}
        if(!game.roomToRide(b)){p.sendMessage("Move to open ground with enough headroom to ride.");return;}
        game.cancelPath(b);b.aim=0;b.steer=0;b.heading=null;
        if(!b.mob.addPassenger(p) || !b.mob.equals(p.getVehicle())){p.sendMessage("Could not mount. Try again on clear ground.");return;}
        p.sendMessage("Riding "+b.s.name()+" • WASD to steer • R to aim • Shift to exit");
        game.frame(p);
    }
    void transfer(Player p,Block door,int page,Pet pet){
        var body=game.out.get(p.getUniqueId());
        if(body!=null && body.tag.equals(pet.tag()))game.recall(p);
        game.change(p.getUniqueId(),pet,pet.transfer());open(p,door,page);
    }
    void heal(Player p,Pet pet,int amount){heal(p,pet,amount,true);}
    void heal(Player p,Pet pet,int amount,boolean reopen){
        UUID id=p.getUniqueId();
        var b=game.out.get(id);
        if(b!=null)game.sync(b);
        int max=game.guide.get(pet.species()).hp();
        if(!game.book.get(id).contains(pet)){if(reopen)open(p,null,0);return;}
        if(pet.hp()>=max){p.sendMessage("Already at full HP.");return;}
        for(ItemStack item:p.getInventory().getStorageContents()){
            if(item==null || item.getPersistentDataContainer().getOrDefault(game.tonic,PersistentDataType.INTEGER,0)!=amount)continue;
            Pet healed=pet.heal(Math.min(max,pet.hp()+amount));
            if(game.change(id,pet,healed)){
                item.subtract();
                if(b!=null && b.tag.equals(pet.tag()))b.mob.setHealth(healed.hp());
                if(reopen)open(p,null,0);
            }
            return;
        }
        p.sendMessage("Buy a +"+amount+" tonic in the General Store.");
    }
    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p) || !m.owner.equals(p.getUniqueId()) || !e.isLeftClick() && !e.isRightClick())return;
        Runnable action=m.actions.get(e.getRawSlot());if(action==null)return;
        Bukkit.getScheduler().runTask(game.plugin,()->{
            if(p.isOnline() && !p.isDead() && game.plugin.active(p) && p.getOpenInventory().getTopInventory().getHolder()==m && access(p,m.door))action.run();
        });
    }
    @EventHandler public void drag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Menu)e.setCancelled(true);}
}
