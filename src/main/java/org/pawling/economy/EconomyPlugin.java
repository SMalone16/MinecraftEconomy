package org.pawling.economy;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scoreboard.*;
import java.io.IOException;
import java.util.*;

public final class EconomyPlugin extends JavaPlugin implements Listener {
    private World world;
    private Ledger ledger;
    private List<Rules.Plot> plots;
    private long start,landRate,firstFine,increment,breakFine;
    private int free,animalLimit;
    // Read from the asynchronous pre-login thread; publish only after successful initialization.
    private volatile boolean ready;
    private NamespacedKey vendorKey;
    private final Map<Material,Long> sell=new LinkedHashMap<>();
    private record Pack(int quantity,long price) {}
    private final Map<Material,Pack> packs=new LinkedHashMap<>();
    private final Map<UUID,List<String>> displayed=new HashMap<>();
    private final Map<UUID,Scoreboard> boards=new HashMap<>();
    private static final Set<String> CROPS=Set.of("WHEAT","CARROTS","POTATOES","BEETROOTS","MELON","PUMPKIN","SWEET_BERRY_BUSH","CAVE_VINES","CAVE_VINES_PLANT","COCOA","SUGAR_CANE","BAMBOO","KELP","KELP_PLANT","NETHER_WART");
    private static final Set<String> FOOD=Set.of("COW","MOOSHROOM","PIG","SHEEP","CHICKEN","RABBIT","COD","SALMON","TROPICAL_FISH","PUFFERFISH");

    @Override public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this,this);
        try {
            world=Bukkit.getWorld(getConfig().getString("world","world"));
            if(world==null) throw new IllegalStateException("Configured world is not loaded");
            start=positive("starting-cents"); landRate=positive("land-cents-per-square-foot");
            firstFine=positive("placement-first-fine-cents"); increment=positive("placement-increment-cents");
            breakFine=positive("wilderness-break-fine-cents");
            free=getConfig().getInt("free-placements"); animalLimit=getConfig().getInt("animals-per-day");
            if(free<0 || free>1000 || animalLimit<0 || animalLimit>100) throw new IllegalArgumentException("Invalid daily limits");
            if(landRate>1_000_000) throw new IllegalArgumentException("Land price too high");
            ledger=new Ledger(getDataFolder().toPath().resolve("ledger.yml"),world.getSpawnLocation().getBlockX(),world.getSpawnLocation().getBlockZ());
            plots=Rules.plots(ledger.originX,ledger.originZ);
            vendorKey=new NamespacedKey(this,"vendor");
            ConfigurationSection s=getConfig().getConfigurationSection("sell-cents");
            if(s!=null) for(String key:s.getKeys(false)) sell.put(material(key),positive("sell-cents."+key));
            ConfigurationSection p=getConfig().getConfigurationSection("packs");
            if(p!=null) for(String key:p.getKeys(false)) {
                Material m=material(key); int n=getConfig().getInt("packs."+key+".quantity");
                if(n<1 || n>m.getMaxStackSize() || sell.containsKey(m)) throw new IllegalArgumentException("Invalid/arbitrage pack "+key);
                packs.put(m,new Pack(n,positive("packs."+key+".cents")));
            }
            if(sell.size()>54 || packs.size()>27) throw new IllegalArgumentException("Catalog exceeds menu capacity");
            // Old identity-reviewed values are intentionally ignored. They were acknowledgements,
            // not authentication. Keep server access/identity policy outside the gameplay plugin.
            if(!Bukkit.getOnlineMode()) getLogger().warning("Offline-mode identities are not authenticated by Minecraft Economy. Use a restricted, backed-up playtest; public usernames can be impersonated. Do not grant in-game operator privileges.");
            if(!Bukkit.getOperators().isEmpty()) getLogger().warning("Player operators are configured. Use the local console instead, especially with offline identities.");
            setupVendors(Bukkit.getConsoleSender());
            Bukkit.getScheduler().runTaskTimer(this,()->{
                if(!ready) return;
                for(Player player:Bukkit.getOnlinePlayers()) if(inWorld(player.getWorld())) hud(player);
            },20L,20L);
            ready=true;
            getLogger().info("Minecraft Economy ready. Merchant setup is automatic; economy setup is only an optional console repair command.");
        } catch(Exception ex) {
            getLogger().log(java.util.logging.Level.SEVERE,"Economy initialization failed; logins locked to protect game state",ex);
        }
    }
    private long positive(String key) {
        long n=getConfig().getLong(key,-1);
        if(n<1 || n>1_000_000_000L) throw new IllegalArgumentException("Invalid "+key);
        return n;
    }
    private Material material(String name) {
        Material m=Material.matchMaterial(name);
        if(m==null || !m.isItem() || m.isAir()) throw new IllegalArgumentException("Invalid item "+name);
        return m;
    }
    private boolean inWorld(World w) { return world!=null && world.equals(w); }
    private boolean active(Player p) { return ready && inWorld(p.getWorld()); }
    private long day() { return Math.max(0,world.getFullTime()/24000L); }
    private Rules.Account account(Player p) {
        return ledger.accounts.getOrDefault(p.getUniqueId(),new Rules.Account(start,day(),0,Set.of(),"Settlement grant")).atDay(day());
    }
    private void note(Player p,String message) { p.sendActionBar(Component.text(message)); }
    private boolean save(Player p,Rules.Account a,String plot) {
        try { ledger.commit(p.getUniqueId(),a,plot); }
        catch(IOException|RuntimeException ex) { getLogger().log(java.util.logging.Level.SEVERE,"Ledger write failed",ex); note(p,"Transaction unavailable. Tell the teacher."); return false; }
        try { hud(p); } catch(RuntimeException ex) { getLogger().log(java.util.logging.Level.WARNING,"HUD update failed after commit",ex); }
        return true;
    }
    private boolean hub(Location l) {
        return Math.abs((long)l.getBlockX()-ledger.originX)<=12 && Math.abs((long)l.getBlockZ()-ledger.originZ)<=12;
    }
    private Rules.Plot plotAt(Location l) {
        for(Rules.Plot p:plots) if(p.contains(l.getBlockX(),l.getBlockZ())) return p;
        return null;
    }
    private UUID owner(Location l) {
        Rules.Plot plot=plotAt(l); return plot==null?null:ledger.owners.get(plot.id());
    }
    private boolean barred(Player p,Location l) {
        UUID o=owner(l); return hub(l) || (o!=null && !o.equals(p.getUniqueId()));
    }
    private boolean own(Player p,Location l) { return p.getUniqueId().equals(owner(l)); }
    private boolean resource(Material m) {
        String n=m.name(); return n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_ORE") || CROPS.contains(n);
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void preLogin(AsyncPlayerPreLoginEvent e) {
        // No world, Bukkit player or ledger access from this asynchronous event.
        // Do not allow() an already denied login or override another plugin's authentication.
        if(!ready && e.getLoginResult()==AsyncPlayerPreLoginEvent.Result.ALLOWED)
            e.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,"Settlement could not initialize. Please tell the teacher to check the server log.");
    }
    @EventHandler public void join(PlayerJoinEvent e) {
        Player p=e.getPlayer();
        if(!ready) { p.kick(Component.text("Settlement could not initialize. Please tell the teacher.")); return; }
        if(!inWorld(p.getWorld())) p.teleport(world.getSpawnLocation());
        if(!ledger.accounts.containsKey(p.getUniqueId()) && !save(p,account(p),null)) { p.kick(Component.text("Account unavailable")); return; }
        hud(p);
        p.sendTitle("§6Minecraft Economy","§fExplore · trade · settle",10,65,15);
    }
    @EventHandler public void quit(PlayerQuitEvent e) { displayed.remove(e.getPlayer().getUniqueId()); boards.remove(e.getPlayer().getUniqueId()); }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void breakBlock(BlockBreakEvent e) {
        Player p=e.getPlayer(); if(!inWorld(e.getBlock().getWorld())) return;
        Location l=e.getBlock().getLocation();
        if(!active(p) || barred(p,l)) { e.setCancelled(true); note(p,"Protected land."); return; }
        if(own(p,l) || resource(e.getBlock().getType())) return;
        Rules.Account a=account(p);
        if(a.cents()<breakFine || !save(p,a.change(-breakFine,"Excavation fine "+Rules.money(breakFine)),null)) {
            e.setCancelled(true); note(p,"Cannot excavate: fine "+Rules.money(breakFine)); return;
        }
        note(p,"Unowned land excavation: -"+Rules.money(breakFine));
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void place(BlockPlaceEvent e) {
        Player p=e.getPlayer(); if(!inWorld(e.getBlock().getWorld())) return;
        Set<Location> positions=new HashSet<>();
        if(e instanceof BlockMultiPlaceEvent multi) for(BlockState b:multi.getReplacedBlockStates()) positions.add(b.getLocation());
        positions.add(e.getBlockPlaced().getLocation());
        if(!active(p) || positions.stream().anyMatch(l->barred(p,l))) { e.setCancelled(true); note(p,"Protected land."); return; }
        Rules.Account a=account(p);
        long fine=Rules.placementFine(a.placed(),positions.size(),free,firstFine,increment);
        if(a.cents()<fine || !save(p,a.place(positions.size(),fine),null)) {
            e.setCancelled(true); note(p,"Construction denied: "+Rules.money(fine)+" required."); return;
        }
        note(p,fine>0?"Construction fine: -"+Rules.money(fine):Math.max(0,free-a.placed()-positions.size())+" free placements remaining today");
    }
    private Player attacker(Entity e) {
        if(e instanceof Player p) return p;
        if(e instanceof Projectile pr) { ProjectileSource shooter=pr.getShooter(); if(shooter instanceof Player p) return p; }
        return null;
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void hunt(EntityDamageByEntityEvent e) {
        if(!inWorld(e.getEntity().getWorld())) return;
        Player p=attacker(e.getDamager());
        if(p==null) {
            if(e.getDamager() instanceof Tameable || (e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Tameable)) e.setCancelled(true);
            return;
        }
        if(!active(p) || e.getEntity() instanceof Player || barred(p,e.getEntity().getLocation())) { e.setCancelled(true); return; }
        String type=e.getEntityType().name();
        if(!FOOD.contains(type)) {
            if(e.getEntity() instanceof Animals || e.getEntity() instanceof Fish || e.getEntity() instanceof Villager || e.getEntity() instanceof ArmorStand) { e.setCancelled(true); note(p,"Only food animals may be hunted."); }
            return;
        }
        if(e.getFinalDamage()<=0) return;
        Rules.Account a=account(p); UUID id=e.getEntity().getUniqueId();
        if(a.hunted().contains(id)) return;
        if(a.hunted().size()>=animalLimit || !save(p,a.hunt(id),null)) { e.setCancelled(true); note(p,"Daily hunting limit reached."); return; }
        note(p,(a.hunted().size()+1)+"/"+animalLimit+" animals hunted today");
    }
    @EventHandler(ignoreCancelled=true) public void portal(PlayerPortalEvent e) {
        if(inWorld(e.getFrom().getWorld())) { e.setCancelled(true); note(e.getPlayer(),"The settlement is in the Overworld."); }
    }
    @EventHandler(ignoreCancelled=true) public void sleep(PlayerBedEnterEvent e) {
        if(inWorld(e.getBed().getWorld())) { e.setCancelled(true); note(e.getPlayer(),"Days cannot be skipped."); }
    }
    @EventHandler(ignoreCancelled=true) public void bucket(PlayerBucketEmptyEvent e) { if(inWorld(e.getPlayer().getWorld())) { e.setCancelled(true); note(e.getPlayer(),"Liquid placement is disabled in this playtest."); } }
    @EventHandler(ignoreCancelled=true) public void bucketFill(PlayerBucketFillEvent e) { if(inWorld(e.getPlayer().getWorld())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void ignite(BlockIgniteEvent e) { if(inWorld(e.getBlock().getWorld())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void burn(BlockBurnEvent e) { if(inWorld(e.getBlock().getWorld())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void piston(BlockPistonExtendEvent e) { if(inWorld(e.getBlock().getWorld())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void pistonBack(BlockPistonRetractEvent e) { if(inWorld(e.getBlock().getWorld())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void explode(EntityExplodeEvent e) { if(inWorld(e.getLocation().getWorld())) { e.blockList().clear(); e.setCancelled(true); } }
    @EventHandler(ignoreCancelled=true) public void explodeBlock(BlockExplodeEvent e) { if(inWorld(e.getBlock().getWorld())) { e.blockList().clear(); e.setCancelled(true); } }
    @EventHandler(ignoreCancelled=true) public void change(EntityChangeBlockEvent e) { if(inWorld(e.getBlock().getWorld()) && !(e.getEntity() instanceof Player)) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void flow(BlockFromToEvent e) {
        if(!ready || !inWorld(e.getBlock().getWorld())) return;
        Location from=e.getBlock().getLocation(),to=e.getToBlock().getLocation();
        if(hub(to) || !Objects.equals(owner(from),owner(to))) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void grow(StructureGrowEvent e) {
        if(!ready || !inWorld(e.getWorld())) return;
        UUID source=owner(e.getLocation());
        if(e.getBlocks().stream().anyMatch(b->hub(b.getLocation()) || !Objects.equals(source,owner(b.getLocation())))) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void interactEntity(PlayerInteractEntityEvent e) {
        if(active(e.getPlayer()) && barred(e.getPlayer(),e.getRightClicked().getLocation())) e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent e) {
        Player p=e.getPlayer(); Block b=e.getClickedBlock();
        if(b==null || !inWorld(b.getWorld())) return;
        if(!active(p)) { e.setCancelled(true); return; }
        Location l=b.getLocation();
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && e.getHand()==EquipmentSlot.HAND && hub(l) && b.getType().name().endsWith("_SIGN") && b.getState() instanceof Sign sign) {
            String kind=sign.getPersistentDataContainer().get(vendorKey,PersistentDataType.STRING);
            if(kind!=null) {
                e.setCancelled(true);
                switch(kind) { case "land"->openLand(p); case "market"->openMarket(p); case "supplies"->openPacks(p); }
                return;
            }
        }
        if(e.getAction()==Action.PHYSICAL) { if(!own(p,l)) e.setCancelled(true); return; }
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && barred(p,l)) { e.setCancelled(true); return; }
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && !own(p,l) && e.getItem()!=null) {
            String n=e.getItem().getType().name();
            if(n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.equals("FLINT_AND_STEEL") || n.equals("FIRE_CHARGE")) e.setCancelled(true);
        }
    }

    private void hud(Player p) {
        if(!active(p)) return;
        Rules.Account a=account(p); UUID id=p.getUniqueId(); Location loc=p.getLocation();
        String land=hub(loc)?"Town commons":own(p,loc)?"Your property":owner(loc)!=null?"Private land":"Wilderness";
        List<String> lines=List.of("§aWallet "+Rules.money(a.cents()),"§fBuild "+Math.max(0,free-a.placed())+"/"+free+" free","§eNext fine "+Rules.money(Rules.placementFine(a.placed(),1,free,firstFine,increment)),"§fHunt "+a.hunted().size()+"/"+animalLimit,"§7"+land,"§8Day "+(a.day()+1));
        if(lines.equals(displayed.get(id))) return;
        Scoreboard board=boards.computeIfAbsent(id,k->{
            Scoreboard sb=Bukkit.getScoreboardManager().getNewScoreboard();
            Objective ob=sb.registerNewObjective("settlement",Criteria.DUMMY,"§6§lSETTLEMENT");
            ob.setDisplaySlot(DisplaySlot.SIDEBAR); p.setScoreboard(sb); return sb;
        });
        List<String> old=displayed.put(id,lines);
        if(old!=null) for(String s:old) if(!lines.contains(s)) board.resetScores(s);
        Objective ob=board.getObjective("settlement");
        if(ob!=null) for(int i=0;i<lines.size();i++) ob.getScore(lines.get(i)).setScore(lines.size()-i);
    }
    private enum MenuType { LAND,CONFIRM,MARKET,PACKS }
    private static final class Menu implements InventoryHolder {
        final MenuType type; final Map<Integer,Object> choices=new HashMap<>(); Inventory inventory;
        Menu(MenuType type) { this.type=type; }
        @Override public Inventory getInventory() { return inventory; }
    }
    private Menu menu(MenuType type,int size,String title) {
        Menu m=new Menu(type); m.inventory=Bukkit.createInventory(m,size,title); return m;
    }
    private ItemStack item(Material material,String name,List<String> lore) {
        ItemStack i=new ItemStack(material); ItemMeta meta=i.getItemMeta();
        meta.setDisplayName(name); meta.setLore(lore); i.setItemMeta(meta); return i;
    }
    private void add(Menu menu,int slot,Object choice,ItemStack item) { menu.choices.put(slot,choice); menu.inventory.setItem(slot,item); }
    private void openLand(Player p) {
        Menu m=menu(MenuType.LAND,27,"Land Office");
        int slot=0;
        for(Rules.Plot plot:plots) if(!ledger.owners.containsKey(plot.id())) {
            add(m,slot++,plot,item(Material.PAPER,"§f"+plot.squareFeet()+" ft²",List.of("§7Center X: "+plot.x(),"§7Center Z: "+plot.z())));
        }
        p.openInventory(m.inventory);
    }
    private void confirm(Player p,Rules.Plot plot) {
        if(ledger.owners.containsKey(plot.id())) { note(p,"Plot is no longer available."); openLand(p); return; }
        Menu m=menu(MenuType.CONFIRM,9,"Confirm land purchase");
        add(m,3,plot,item(Material.EMERALD,"§aPurchase "+Rules.money(plot.price(landRate)),List.of(plot.squareFeet()+" ft²","X: "+plot.x()+"  Z: "+plot.z())));
        add(m,5,"back",item(Material.BARRIER,"§cBack",List.of()));
        p.openInventory(m.inventory);
    }
    private void openMarket(Player p) {
        Menu m=menu(MenuType.MARKET,54,"Resource Exchange"); int slot=0;
        for(var entry:sell.entrySet()) {
            // Older clients may translate modern item types; generic paper labels remain readable.
            Material mat=entry.getKey();
            add(m,slot++,mat,item(Material.PAPER,"§a"+mat.name().replace('_',' '),List.of("§f"+Rules.money(entry.getValue())+" each","Left: sell 1  Right: sell 8","Shift: sell 32")));
        }
        p.openInventory(m.inventory);
    }
    private void openPacks(Player p) {
        Menu m=menu(MenuType.PACKS,27,"Building Supplies"); int slot=0;
        for(var entry:packs.entrySet()) {
            Pack pack=entry.getValue();
            add(m,slot++,entry.getKey(),item(Material.PAPER,"§e"+entry.getKey().name().replace('_',' '),List.of(pack.quantity()+" blocks/items",Rules.money(pack.price()),"Click to purchase")));
        }
        p.openInventory(m.inventory);
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void click(InventoryClickEvent e) {
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p) || !active(p) || !hub(p.getLocation())) return;
        if(e.getRawSlot()<0 || e.getRawSlot()>=m.inventory.getSize()) return;
        if(!(e.getClick()==ClickType.LEFT || e.getClick()==ClickType.RIGHT || e.getClick()==ClickType.SHIFT_LEFT || e.getClick()==ClickType.SHIFT_RIGHT)) return;
        Object choice=m.choices.get(e.getRawSlot()); if(choice==null) return;
        // Bukkit requires view changes to occur on the next tick.
        Bukkit.getScheduler().runTask(this,()->{
            if(!p.isOnline() || !active(p) || !hub(p.getLocation()) || p.getOpenInventory().getTopInventory().getHolder()!=m) return;
            switch(m.type) {
                case LAND -> confirm(p,(Rules.Plot)choice);
                case CONFIRM -> { if(choice instanceof Rules.Plot plot) buyLand(p,plot); else openLand(p); }
                case MARKET -> trade(p,(Material)choice,e.isShiftClick()?32:e.isRightClick()?8:1);
                case PACKS -> buyPack(p,(Material)choice);
            }
        });
    }
    @EventHandler public void drag(InventoryDragEvent e) { if(e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true); }
    private void buyLand(Player p,Rules.Plot plot) {
        if(ledger.owners.containsKey(plot.id())) { note(p,"Plot already sold."); openLand(p); return; }
        Rules.Account a=account(p); long cost=plot.price(landRate);
        if(a.cents()<cost) { note(p,"Insufficient funds: "+Rules.money(cost)); return; }
        if(save(p,a.change(-cost,"Purchased "+plot.id()),plot.id())) { p.closeInventory(); note(p,"Land purchased! Center X "+plot.x()+" Z "+plot.z()); }
    }
    private void trade(Player p,Material mat,int n) {
        ItemStack plain=new ItemStack(mat); ItemStack[] items=p.getInventory().getStorageContents();
        int count=0;
        for(ItemStack stack:items) if(stack!=null && stack.isSimilar(plain)) count+=stack.getAmount();
        if(count<n) { note(p,"You need "+n+" matching items."); return; }
        long gain=Math.multiplyExact(sell.get(mat),n); Rules.Account a=account(p);
        if(gain>Rules.MAX_CENTS-a.cents()) { note(p,"Wallet limit reached."); return; }
        if(!save(p,a.change(gain,"Sold "+n+" "+mat.name()),null)) return;
        int remaining=n;
        for(int i=0;i<items.length && remaining>0;i++) if(items[i]!=null && items[i].isSimilar(plain)) {
            int take=Math.min(remaining,items[i].getAmount());
            if(take==items[i].getAmount()) items[i]=null; else items[i].setAmount(items[i].getAmount()-take);
            remaining-=take;
        }
        p.getInventory().setStorageContents(items);
        note(p,"Sold "+n+" for "+Rules.money(gain));
    }
    private void buyPack(Player p,Material mat) {
        Pack pack=packs.get(mat); Rules.Account a=account(p);
        if(a.cents()<pack.price()) { note(p,"Insufficient funds."); return; }
        ItemStack plain=new ItemStack(mat); int room=0;
        for(ItemStack i:p.getInventory().getStorageContents()) {
            if(i==null || i.getType().isAir()) room+=mat.getMaxStackSize();
            else if(i.isSimilar(plain)) room+=Math.max(0,mat.getMaxStackSize()-i.getAmount());
        }
        if(room<pack.quantity()) { note(p,"Make inventory space."); return; }
        if(!save(p,a.change(-pack.price(),"Purchased "+mat.name()),null)) return;
        p.getInventory().addItem(new ItemStack(mat,pack.quantity()));
        note(p,"Purchased "+pack.quantity()+" for "+Rules.money(pack.price()));
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        if(!(sender instanceof ConsoleCommandSender)) { sender.sendMessage("Teacher console only."); return true; }
        if(!ready) { sender.sendMessage("Economy initialization failed; see logs."); return true; }
        if(args.length==1 && args[0].equalsIgnoreCase("setup")) {
            setupVendors(sender);
            return true;
        }
        if(args.length==3 && args[0].equalsIgnoreCase("credit")) {
            Player p=Bukkit.getPlayerExact(args[1]); if(p==null || !active(p)) { sender.sendMessage("Player must be online in the economy world."); return true; }
            try {
                long dollars=Long.parseLong(args[2]); long amount=Math.multiplyExact(dollars,100);
                Rules.Account a=account(p); if(amount<=0 || amount>Rules.MAX_CENTS-a.cents()) throw new IllegalArgumentException();
                sender.sendMessage(save(p,a.change(amount,"Teacher assistance"),null)?"Credited.":"Credit failed.");
            } catch(IllegalArgumentException|ArithmeticException ex) { sender.sendMessage("Use positive whole dollars within the wallet limit."); }
            return true;
        }
        return false;
    }
    private void setupVendors(CommandSender sender) {
        // Repeat-safe on every startup. Never reset the origin, balances, plots or world.
        String[][] vendors={{"land","LAND OFFICE","Browse plots"},{"market","RESOURCE MARKET","Sell materials"},{"supplies","SUPPLY STORE","Buy material packs"}};
        for(int i=0;i<vendors.length;i++) {
            String[] vendor=vendors[i];
            try { installSign((i-1)*3,vendor[0],vendor[1],vendor[2],sender); }
            catch(RuntimeException ex) {
                getLogger().log(java.util.logging.Level.WARNING,"Could not install "+vendor[1]+"; economy setup can retry without resetting data.",ex);
            }
        }
    }
    private List<int[]> vendorColumns(int dx) {
        List<int[]> columns=new ArrayList<>();
        int x=ledger.originX+dx,z=ledger.originZ+3;
        for(int radius=0;radius<=4;radius++) {
            for(int dz=-radius;dz<=radius;dz++) for(int offset=-radius;offset<=radius;offset++) {
                if(Math.max(Math.abs(offset),Math.abs(dz))==radius) columns.add(new int[]{x+offset,z+dz});
            }
        }
        return columns;
    }
    private boolean safeFloor(Block floor) {
        String type=floor.getType().name();
        return floor.getType().isSolid() && !type.endsWith("_LEAVES") && !type.endsWith("_LOG") &&
            !type.endsWith("_WOOD") && !type.equals("CACTUS") && !type.equals("MAGMA_BLOCK") &&
            !type.equals("POWDER_SNOW");
    }
    private boolean canReachSign(int x,int y,int z) {
        int[][] directions={{1,0},{-1,0},{0,1},{0,-1}};
        for(int[] d:directions) {
            int nx=x+d[0], nz=z+d[1];
            if(safeFloor(world.getBlockAt(nx,y-1,nz)) && world.getBlockAt(nx,y,nz).getType().isAir()
                && world.getBlockAt(nx,y+1,nz).getType().isAir()) return true;
        }
        return false;
    }
    private void installSign(int dx,String kind,String title,String detail,CommandSender sender) {
        List<int[]> columns=vendorColumns(dx);
        // Check all candidate positions for an existing tagged sign before creating one.
        // Includes the original exact locations from the previous manual setup.
        for(int[] column:columns) {
            int x=column[0],z=column[1];
            for(int y=world.getMinHeight()+1;y<world.getMaxHeight();y++) {
                Block b=world.getBlockAt(x,y,z);
                if(b.getType().name().endsWith("_SIGN") && b.getState() instanceof Sign s &&
                   kind.equals(s.getPersistentDataContainer().get(vendorKey,PersistentDataType.STRING))) {
                    sender.sendMessage(title+" ready at "+x+" "+y+" "+z); return;
                }
            }
        }
        for(int[] column:columns) {
            int x=column[0],z=column[1];
            int y=world.getHighestBlockYAt(x,z,HeightMap.MOTION_BLOCKING_NO_LEAVES)+1;
            if(y<world.getMinHeight()+1 || y+1>=world.getMaxHeight() || y<1 ||
                !safeFloor(world.getBlockAt(x,y-1,z)) || !world.getBlockAt(x,y,z).getType().isAir() ||
                !world.getBlockAt(x,y+1,z).getType().isAir() || !canReachSign(x,y,z)) continue;
            Block block=world.getBlockAt(x,y,z);
            block.setType(Material.OAK_SIGN,false);
            Sign sign=(Sign)block.getState();
            sign.setLine(0,"§6"+title); sign.setLine(1,detail); sign.setLine(2,"Right-click");
            sign.getPersistentDataContainer().set(vendorKey,PersistentDataType.STRING,kind); sign.setWaxed(true);
            if(sign.update(true,false)) { sender.sendMessage(title+" installed at "+x+" "+y+" "+z); return; }
            // Restore the air cell we created if the sign could not be committed.
            block.setType(Material.AIR,false);
        }
        sender.sendMessage("No safe sign location for "+title+" near settlement spawn. Prepare safe ground and run economy setup from the console.");
    }
}
