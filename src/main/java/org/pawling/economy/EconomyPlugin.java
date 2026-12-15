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
    private int free,animalLimit,lumberLimit;
    private Town town;
    private final Map<Location,Long> boostedSaplings=new HashMap<>();
    private long boostClock;
    private int boostTicks;
    private Job job(Player p){return ledger.jobs.get(p.getUniqueId());}
    private boolean hasJob(Player p,Job j){return job(p)==j;}
    private boolean farmAccess(Player p,Location l){return town.farm(l) && hasJob(p,Job.FARMER);}
    private boolean guildRate(Player p,Job guild,Material mat,boolean buying){return guild!=null && hasJob(p,guild) && guild.accepts(mat,buying);}
    private long salePrice(Player p,Job guild,Material m){return Job.sale(sell.get(m),guildRate(p,guild,m,false));}
    private long purchasePrice(Player p,Job guild,Material m){return Job.purchase(packs.get(m).price(),guildRate(p,guild,m,true));}
    private Frontier frontier;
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
        String stage="configuration";
        try {
            // Bukkit's explicit getLong(path, default) bypasses bundled defaults; copy
            // new keys into old configs before validating the migrated settings.
            getConfig().options().copyDefaults(true);
            saveConfig();
            world=Bukkit.getWorld(getConfig().getString("world","world"));
            if(world==null) throw new IllegalStateException("Configured world is not loaded");
            start=positive("starting-cents"); landRate=positive("land-cents-per-square-foot");
            firstFine=positive("settlement-v2.placement-first-fine-cents"); increment=positive("settlement-v2.placement-increment-cents");
            breakFine=positive("settlement-v3.excavation-fine-cents");
            boostTicks=Math.max(100,getConfig().getInt("settlement-v3.sapling-boost-ticks",340));
            lumberLimit=getConfig().getInt("settlement-v2.lumber-limit",64);
            if(lumberLimit<1 || lumberLimit>10000) throw new IllegalArgumentException("Invalid lumber limit");
            free=getConfig().getInt("free-placements"); animalLimit=getConfig().getInt("animals-per-day");
            if(free<0 || free>1000 || animalLimit<0 || animalLimit>100) throw new IllegalArgumentException("Invalid daily limits");
            if(landRate>1_000_000) throw new IllegalArgumentException("Land price too high");
            stage="persistent ledger";
            ledger=new Ledger(getDataFolder().toPath().resolve("ledger.yml"),world.getSpawnLocation().getBlockX(),world.getSpawnLocation().getBlockZ());
            plots=ledger.plots;
            vendorKey=new NamespacedKey(this,"vendor");
            stage="shop catalog";
            Market market=new Market();
            sell.putAll(market.sell);
            market.buy.forEach((m,p)->packs.put(m,new Pack(p.quantity(),p.cents())));
            stage="town data";
            town=new Town(this,world,ledger,vendorKey);
            frontier=new Frontier(this,world);
            // Old identity-reviewed values are intentionally ignored. They were acknowledgements,
            // not authentication. Keep server access/identity policy outside the gameplay plugin.
            if(!Bukkit.getOnlineMode()) getLogger().warning("Offline-mode identities are not authenticated by Minecraft Economy. Use a restricted, backed-up playtest; public usernames can be impersonated. Do not grant in-game operator privileges.");
            if(!Bukkit.getOperators().isEmpty()) getLogger().warning("Player operators are configured. Use the local console instead, especially with offline identities.");
            stage="town generation and map setup";
            town.setup();
            stage="wilderness rules";
            frontier.start();
            stage="HUD scheduler";
            Bukkit.getScheduler().runTaskTimer(this,()->{
                if(!ready) return;
                for(Player player:Bukkit.getOnlinePlayers()) { adaptDistance(player); if(inWorld(player.getWorld())){hud(player);town.showMaps(player);}else town.forget(player); }
            },20L,20L);
            Bukkit.getScheduler().runTaskTimer(this,this::boostTrees,20L,20L);
            Bukkit.getScheduler().runTaskTimer(this,()->{if(ready && !world.getPlayers().isEmpty())town.ensureGolems();},200L,200L);
            ready=true;
            getLogger().info("Minecraft Economy ready. Merchant setup is automatic; economy setup is only an optional console repair command.");
        } catch(Exception ex) {
            getLogger().log(java.util.logging.Level.SEVERE,"Economy initialization failed during "+stage+"; logins locked to protect game state",ex);
        }
    }
    @Override public void onDisable(){ready=false;for(Player p:Bukkit.getOnlinePlayers())restoreDistance(p);if(frontier!=null)frontier.stop();}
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
    private boolean safeZone(Location l){return inWorld(l.getWorld()) && Rules.settlement(l.getBlockX(),l.getBlockZ());}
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
        UUID o=owner(l); return hub(l) || town.road(l) || (o!=null && !o.equals(p.getUniqueId()));
    }
    private boolean own(Player p,Location l) { return p.getUniqueId().equals(owner(l)); }
    private boolean lumber(Material m){String n=m.name();return n.endsWith("_LOG") || n.endsWith("_WOOD") || n.endsWith("_STEM") || n.endsWith("_HYPHAE");}
    private boolean resource(Material m) {
        String n=m.name(); return lumber(m) || n.endsWith("_ORE") || CROPS.contains(n) || Tag.FLOWERS.isTagged(m) ||
            n.endsWith("_SAPLING") || n.endsWith("_LEAVES") || n.equals("SHORT_GRASS") || n.equals("TALL_GRASS") ||
            n.equals("FERN") || n.equals("LARGE_FERN") || n.endsWith("_MUSHROOM") || n.equals("DEAD_BUSH") ||
            n.equals("VINE") || n.equals("LILY_PAD") || n.equals("SEAGRASS") || n.equals("TALL_SEAGRASS");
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
        boolean first=!ledger.accounts.containsKey(p.getUniqueId());
        String oldName=ledger.names.put(p.getUniqueId(),p.getName());
        if((first || !p.getName().equals(oldName)) && !save(p,account(p),null)) { p.kick(Component.text("Account unavailable")); return; }
        if(first)p.teleport(world.getSpawnLocation().add(0.5,0,0.5));
        hud(p);
        p.sendTitle("§6Minecraft Economy",job(p)==null?"§fType /jobs to choose a profession":"§fExplore · trade · settle",10,65,15);
        if(job(p)==null)p.sendMessage("§eUse /jobs anywhere to choose your profession. You can change jobs later.");
    }
    @EventHandler public void quit(PlayerQuitEvent e) { if(town!=null)town.forget(e.getPlayer()); restoreDistance(e.getPlayer()); displayed.remove(e.getPlayer().getUniqueId()); boards.remove(e.getPlayer().getUniqueId()); }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void breakBlock(BlockBreakEvent e) {
        Player p=e.getPlayer(); if(!inWorld(e.getBlock().getWorld())) return;
        Location l=e.getBlock().getLocation();
        if(!active(p)) { e.setCancelled(true); return; }
        if(town.farm(l)){
            if(farmAccess(p,l) && CROPS.contains(e.getBlock().getType().name()))return;
            e.setCancelled(true);note(p,"Farmers only: harvest crops, not the farm structure.");return;
        }
        if(safeZone(l) && (barred(p,l) || town.unownedMarker(e.getBlock()))) { e.setCancelled(true); note(p,"Protected land."); return; }
        if(lumber(e.getBlock().getType()) && !hasJob(p,Job.LUMBERJACK)) {
            Rules.Account a=account(p);
            if(a.lumber()>=lumberLimit || !save(p,a.harvest(),null)) {
                e.setCancelled(true); note(p,"Daily lumber allowance: "+lumberLimit+" logs."); return;
            }
            note(p,"Lumber "+(a.lumber()+1)+"/"+lumberLimit); return;
        }
        if(!safeZone(l) || own(p,l) || resource(e.getBlock().getType()) ||
            (hasJob(p,Job.MINER) && l.getBlockY()<=town.floor()-10 && Job.MINER.stone(e.getBlock().getType()))) return;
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
        if(!active(p)){e.setCancelled(true);return;}
        if(positions.stream().anyMatch(town::farm)){
            if(positions.stream().allMatch(l->farmAccess(p,l) && l.getBlockY()==town.floor()+1) && CROPS.contains(e.getBlockPlaced().getType().name()))return;
            e.setCancelled(true);note(p,"Only farmers can plant crops here.");return;
        }
        if(positions.stream().anyMatch(l->safeZone(l) && barred(p,l))) { e.setCancelled(true); note(p,"Protected land."); return; }
        Rules.Account a=account(p);
        int governed=(int)positions.stream().filter(this::safeZone).count();
        if(governed==0) { trackSapling(p,e.getBlockPlaced());return; }
        long fine=Rules.placementFine(a.placed(),governed,free,firstFine,increment);
        if(a.cents()<fine || !save(p,a.place(governed,fine),null)) {
            e.setCancelled(true); note(p,"Construction denied: "+Rules.money(fine)+" required."); return;
        }
        trackSapling(p,e.getBlockPlaced());
        note(p,fine>0?"Construction fine: -"+Rules.money(fine):Math.max(0,free-a.placed()-governed)+" free placements remaining today");
    }
    private void trackSapling(Player p,Block block){
        if(hasJob(p,Job.LUMBERJACK) && (Tag.SAPLINGS.isTagged(block.getType()) || block.getType()==Material.MANGROVE_PROPAGULE))
            boostedSaplings.put(block.getLocation(),boostClock+boostTicks);
    }
    private void boostTrees(){
        if(!ready)return;
        boostClock+=20;
        for(var entry:new ArrayList<>(boostedSaplings.entrySet())){
            Location l=entry.getKey();if(!world.isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4))continue;
            Block b=l.getBlock();
            if(!Tag.SAPLINGS.isTagged(b.getType()) && b.getType()!=Material.MANGROVE_PROPAGULE){boostedSaplings.remove(l);continue;}
            if(boostClock>=entry.getValue()){
                b.applyBoneMeal(BlockFace.UP);
                boostedSaplings.put(l,boostClock+boostTicks);
            }
        }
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
        if(!active(p)) { e.setCancelled(true); return; }
        if(e.getEntity() instanceof Player) {
            if(safeZone(p.getLocation()) || safeZone(e.getEntity().getLocation()) || frontier.launchedInTown(e.getDamager())) e.setCancelled(true);
            return;
        }
        if(town.defender(e.getEntity()) || town.vendor(e.getEntity())!=null){e.setCancelled(true);return;}
        if(hasJob(p,Job.HUNTER) && e.getDamager() instanceof AbstractArrow)e.setDamage(e.getDamage()*1.5);
        if(safeZone(e.getEntity().getLocation()) && ((barred(p,e.getEntity().getLocation()) && !(e.getEntity() instanceof Spider)) || e.getEntity() instanceof Hanging)) { e.setCancelled(true); return; }
        if(!safeZone(e.getEntity().getLocation())) return;
        String type=e.getEntityType().name();
        if(!FOOD.contains(type)) {
            if(e.getEntity() instanceof Animals || e.getEntity() instanceof Fish || e.getEntity() instanceof Villager || e.getEntity() instanceof ArmorStand) { e.setCancelled(true); note(p,"Only food animals may be hunted."); }
            return;
        }
        if(e.getFinalDamage()<=0 || hasJob(p,Job.HUNTER)) return;
        Rules.Account a=account(p); UUID id=e.getEntity().getUniqueId();
        if(a.hunted().contains(id)) return;
        if(a.hunted().size()>=animalLimit || !save(p,a.hunt(id),null)) { e.setCancelled(true); note(p,"Daily hunting limit reached."); return; }
        note(p,(a.hunted().size()+1)+"/"+animalLimit+" animals hunted today");
    }
    @EventHandler(ignoreCancelled=true) public void bounty(EntityDeathEvent e){
        if(!inWorld(e.getEntity().getWorld()))return;
        Player p=e.getEntity().getKiller();
        if(p==null || !active(p) || !hasJob(p,Job.WARRIOR))return;
        boolean hostile=e.getEntity() instanceof Monster || e.getEntity() instanceof Slime || e.getEntity() instanceof Phantom || e.getEntity() instanceof Ghast;
        if(!hostile)return;
        boolean safe=safeZone(e.getEntity().getLocation());
        if(safe && !(e.getEntity() instanceof Spider))return;
        long gain=safe?100:1200;
        Rules.Account a=account(p);
        if(a.cents()<=Rules.MAX_CENTS-gain && save(p,a.change(gain,"Warrior bounty"),null))note(p,"Bounty +"+Rules.money(gain));
    }
    @EventHandler(ignoreCancelled=true) public void portal(PlayerPortalEvent e) {
        if(inWorld(e.getFrom().getWorld())) { e.setCancelled(true); note(e.getPlayer(),"The settlement is in the Overworld."); }
    }
    @EventHandler(ignoreCancelled=true) public void sleep(PlayerBedEnterEvent e) {
        if(inWorld(e.getBed().getWorld())) { e.setCancelled(true); note(e.getPlayer(),"Days cannot be skipped."); }
    }
    @EventHandler(ignoreCancelled=true) public void bucket(PlayerBucketEmptyEvent e) { if(safeZone(e.getBlock().getLocation())) { e.setCancelled(true); note(e.getPlayer(),"Liquid placement is disabled inside the settlement."); } }
    @EventHandler(ignoreCancelled=true) public void bucketFill(PlayerBucketFillEvent e) { if(safeZone(e.getBlock().getLocation())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void ignite(BlockIgniteEvent e) { if(safeZone(e.getBlock().getLocation())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void burn(BlockBurnEvent e) { if(safeZone(e.getBlock().getLocation())) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void piston(BlockPistonExtendEvent e) { if(safeZone(e.getBlock().getLocation()) || e.getBlocks().stream().anyMatch(b->safeZone(b.getLocation()) || safeZone(b.getRelative(e.getDirection()).getLocation()))) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void pistonBack(BlockPistonRetractEvent e) { if(safeZone(e.getBlock().getLocation()) || e.getBlocks().stream().anyMatch(b->safeZone(b.getLocation()) || safeZone(b.getRelative(e.getDirection().getOppositeFace()).getLocation()))) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void explode(EntityExplodeEvent e) { if(inWorld(e.getLocation().getWorld())) { e.blockList().removeIf(b->safeZone(b.getLocation())); if(safeZone(e.getLocation())) e.setCancelled(true); } }
    @EventHandler(ignoreCancelled=true) public void explodeBlock(BlockExplodeEvent e) { if(inWorld(e.getBlock().getWorld())) { e.blockList().removeIf(b->safeZone(b.getLocation())); if(safeZone(e.getBlock().getLocation())) e.setCancelled(true); } }
    @EventHandler(ignoreCancelled=true) public void change(EntityChangeBlockEvent e) { if(safeZone(e.getBlock().getLocation()) && !(e.getEntity() instanceof Player)) e.setCancelled(true); }
    @EventHandler(ignoreCancelled=true) public void flow(BlockFromToEvent e) {
        if(!ready || !inWorld(e.getBlock().getWorld())) return;
        Location from=e.getBlock().getLocation(),to=e.getToBlock().getLocation();
        if(safeZone(to) && (!safeZone(from) || hub(to) || !Objects.equals(owner(from),owner(to)))) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void grow(StructureGrowEvent e) {
        if(!ready || !inWorld(e.getWorld())) return;
        UUID source=owner(e.getLocation());
        if(e.getBlocks().stream().anyMatch(b->safeZone(b.getLocation()) && (!safeZone(e.getLocation()) || hub(b.getLocation()) || !Objects.equals(source,owner(b.getLocation()))))) e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true) public void interactEntity(PlayerInteractEntityEvent e) {
        Player p=e.getPlayer();
        if(!active(p))return;
        String vendor=town.vendor(e.getRightClicked());
        if(vendor!=null){
            e.setCancelled(true);
            if(e.getHand()==EquipmentSlot.HAND && hub(p.getLocation()))openVendor(p,vendor);
            return;
        }
        if(safeZone(e.getRightClicked().getLocation()) && barred(p,e.getRightClicked().getLocation())) e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void interact(PlayerInteractEvent e) {
        Player p=e.getPlayer(); Block b=e.getClickedBlock();
        if(b==null || !inWorld(b.getWorld())) return;
        if(!active(p)) { e.setCancelled(true); return; }
        Location l=b.getLocation();
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && e.getHand()==EquipmentSlot.HAND){
            Job destination=town.pad(b);
            if(destination!=null){
                e.setCancelled(true);
                if(!hasJob(p,destination))note(p,destination.name()+" only. Use /jobs to switch.");
                else if(p.isInsideVehicle())note(p,"Dismount first.");
                else if(destination==Job.WARRIOR)p.teleport(town.outpost());
                else mine(p);
                return;
            }
            String parcel=town.parcelSign(b);
            if(parcel!=null){
                e.setCancelled(true);
                Rules.Plot plot=plots.stream().filter(q->q.id().equals(parcel)).findFirst().orElse(null);
                if(plot!=null && !ledger.owners.containsKey(parcel))confirm(p,plot);
                else note(p,plot==null?"This parcel is retired.":"This property is owned.");
                return;
            }
        }
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && e.getHand()==EquipmentSlot.HAND && hub(l) && b.getType().name().endsWith("_SIGN") && b.getState() instanceof Sign sign) {
            String kind=sign.getPersistentDataContainer().get(vendorKey,PersistentDataType.STRING);
            if(kind!=null) {
                e.setCancelled(true);
                openVendor(p,kind);
                return;
            }
        }
        if(!safeZone(l)) return;
        if(town.farm(l)){
            if(!farmAccess(p,l) || e.getAction()==Action.PHYSICAL)e.setCancelled(true);
            else if(e.getAction()==Action.RIGHT_CLICK_BLOCK && e.getItem()!=null && (e.getItem().getType().name().endsWith("_BUCKET") || e.getItem().getType().name().endsWith("_SHOVEL")))e.setCancelled(true);
            return;
        }
        if(hub(l) && e.getAction()==Action.RIGHT_CLICK_BLOCK && (b.getType()==Material.CRAFTING_TABLE || b.getType()==Material.FURNACE || b.getType()==Material.BLAST_FURNACE || b.getType()==Material.GRINDSTONE || b.getType()==Material.COMPOSTER)) return;
        if(e.getAction()==Action.PHYSICAL) { if(!own(p,l)) e.setCancelled(true); return; }
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && barred(p,l)) { e.setCancelled(true); return; }
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && !own(p,l) && e.getItem()!=null) {
            String n=e.getItem().getType().name();
            if(n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.equals("FLINT_AND_STEEL") || n.equals("FIRE_CHARGE")) e.setCancelled(true);
        }
    }

    private void openVendor(Player p,String kind){
        switch(kind){
            case "land"->openLand(p);
            case "market"->openMarket(p);
            case "supplies"->openPacks(p);
            default->{if(kind.startsWith("job:"))openGuild(p,Job.valueOf(kind.substring(4)));}
        }
    }
    private final Map<UUID,Integer> originalDistance=new HashMap<>(), recovery=new HashMap<>();
    private void restoreDistance(Player p){
        UUID id=p.getUniqueId();
        Integer old=originalDistance.remove(id);
        recovery.remove(id);
        if(old!=null && p.getSendViewDistance()==3)p.setSendViewDistance(old);
    }
    private void adaptDistance(Player p){
        UUID id=p.getUniqueId();
        if(!active(p)){restoreDistance(p);return;}
        if(p.getPing()>500 && !originalDistance.containsKey(id) && p.getSendViewDistance()>3){
            originalDistance.put(id,p.getSendViewDistance());
            p.setSendViewDistance(3);
            note(p,"High ping • Reduced chunk traffic");
        }
        if(!originalDistance.containsKey(id))return;
        if(p.getPing()<=0 || p.getPing()>400)recovery.remove(id);
        else if(recovery.merge(id,1,Integer::sum)>=10)restoreDistance(p);
    }

    private final Set<UUID> searching=new HashSet<>();
    private void mine(Player p){
        UUID id=p.getUniqueId();
        if(!searching.add(id))return;
        note(p,"Looking for a nearby cave…");
        new CaveSearch(town,world,ledger.originX+3,ledger.originZ+9,
            l->safeZone(l) && !hub(l) && owner(l)==null && !town.road(l),
            ()->p.isOnline() && active(p) && !p.isDead() && !p.isInsideVehicle()
                && hasJob(p,Job.MINER) && p.getLocation().distanceSquared(town.minePad())<49,
            result->{
                searching.remove(id);
                if(!p.isOnline())return;
                if(result==null)note(p,"No safe cave found nearby or travel cancelled.");
                else if(p.teleport(result))p.sendMessage("Use /spawn to return to town.");
            }).runTaskTimer(this,1,1);
    }
    private void jobs(Player p){

        Menu m=menu(MenuType.JOBS,9,"Choose a profession");
        for(Job j:Job.values()){
            Material icon=switch(j){
                case MINER->Material.IRON_PICKAXE;
                case LUMBERJACK->Material.IRON_AXE;
                case FARMER->Material.WHEAT;
                case HUNTER->Material.BOW;
                case WARRIOR->Material.SHIELD;
            };
            String perk=switch(j){
                case MINER->"Mine deep stone without excavation fines";
                case LUMBERJACK->"Unlimited logging and faster saplings";
                case FARMER->"Access the community farm";
                case HUNTER->"Unlimited hunting and stronger arrows";
                case WARRIOR->"Travel between armory and outpost";
            };
            add(m,j.ordinal()*2,j,item(icon,"§a"+j.name(),List.of(perk,"Trade at "+j.hall,"Click to review before committing")));
        }
        p.openInventory(m.inventory);
    }
    private void openGuild(Player p,Job j){
        Menu m=menu(MenuType.GUILD,9,j.hall);m.guild=j;
        if(!hasJob(p,j)){
            add(m,4,"join",item(Material.EMERALD,"§aBecome "+j.name(),List.of(job(p)==null?"One active job":"Replaces "+job(p).name()+" and its perks","Click to confirm")));
            add(m,8,"back",item(Material.ARROW,"Choose another job",List.of()));
        }
        else {
            add(m,2,"sell",item(Material.GOLD_INGOT,"§aSell goods",List.of("+20% guild sale price")));
            add(m,6,"buy",item(Material.CHEST,"§bBuy supplies",List.of("20% guild discount")));
        }
        p.openInventory(m.inventory);
    }
    private void hud(Player p) {
        if(!active(p)) return;
        Rules.Account a=account(p); UUID id=p.getUniqueId(); Location loc=p.getLocation();
        Rules.Plot parcel=plotAt(loc);
        UUID holder=parcel==null?null:ledger.owners.get(parcel.id());
        String land=!safeZone(loc)?"Wilderness":town.farm(loc)?"Town farm":hub(loc)?"Town":
            town.road(loc)?"Public road":parcel==null?"Open area":holder==null?"Unowned land":
            id.equals(holder)?"Your property":"Private property";
        List<String> lines=new ArrayList<>();
        lines.add("§aWallet "+Rules.money(a.cents()));
        lines.add((safeZone(loc)?"§b":"§c")+"Area: "+land);
        lines.add("§fX "+loc.getBlockX()+"   Z "+loc.getBlockZ());
        if(holder!=null)lines.add("§7Owner: "+ledger.names.getOrDefault(holder,"Resident"));
        lines.add(job(p)==null?"§eChoose a job: /jobs":"§bJob "+job(p).name());
        lines.add("§6Top 3 • Wallets");
        List<UUID> leaders=ledger.accounts.keySet().stream().filter(ledger.names::containsKey)
            .sorted(java.util.Comparator.<UUID>comparingLong(key->ledger.accounts.get(key).cents()).reversed()
                .thenComparing(ledger.names::get,String.CASE_INSENSITIVE_ORDER)).limit(3).toList();
        for(int i=0;i<3;i++){
            String rank="§f"+(i+1)+". ";
            if(i>=leaders.size()){lines.add(rank+"--");continue;}
            UUID key=leaders.get(i);
            lines.add(rank+ledger.names.get(key)+" "+Rules.money(ledger.accounts.get(key).cents()));
        }
        lines.add(safeZone(loc)?"§fBuild "+Math.max(0,free-a.placed())+"/"+free+" free":"§fBuild unrestricted");
        lines.add(safeZone(loc)?"§eNext fine "+Rules.money(Rules.placementFine(a.placed(),1,free,firstFine,increment)):"§cPvP · inventory at risk");
        lines.add("§fHunt "+(hasJob(p,Job.HUNTER)?"Unlimited":a.hunted().size()+"/"+animalLimit));
        lines.add("§6Logs "+(hasJob(p,Job.LUMBERJACK)?"Unlimited":a.lumber()+"/"+lumberLimit));
        lines.add("§8Day "+(a.day()+1));
        List<String> prior=displayed.get(id);
        if(prior!=null&&!prior.get(1).equals(lines.get(1)))note(p,"Entering "+land);
        if(lines.equals(displayed.get(id))) return;
        Scoreboard board=boards.computeIfAbsent(id,k->{
            Scoreboard sb=Bukkit.getScoreboardManager().getNewScoreboard();
            Objective ob=sb.registerNewObjective("settlement",Criteria.DUMMY,"§6§lSETTLEMENT");
            ob.setDisplaySlot(DisplaySlot.SIDEBAR); p.setScoreboard(sb); return sb;
        });
        List<String> old=displayed.put(id,lines);
        if(old!=null) for(String s:old) if(!lines.contains(s)) board.resetScores(s);
        Objective ob=board.getObjective("settlement");
        if(ob!=null) for(int i=0;i<lines.size();i++) if(old==null || old.size()!=lines.size() || !old.get(i).equals(lines.get(i)))ob.getScore(lines.get(i)).setScore(lines.size()-i);
    }
    private enum MenuType { LAND,CONFIRM,MARKET,PACKS,GUILD,JOBS }
    private static final class Menu implements InventoryHolder {
        final MenuType type; final Map<Integer,Object> choices=new HashMap<>(); Inventory inventory; int page; Job guild; Rules.Plot localPlot;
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
    private void openLand(Player p){openLand(p,0);}
    private void openLand(Player p,int page) {
        List<Rules.Plot> available=plots.stream().filter(plot->!ledger.owners.containsKey(plot.id())).toList();
        Menu m=menu(MenuType.LAND,54,"Land Office"); page=Math.max(0,Math.min(page,Math.max(0,(available.size()-1)/45))); m.page=page;
        int slot=0;
        for(Rules.Plot plot:available.subList(Math.min(page*45,available.size()),Math.min((page+1)*45,available.size())))
            add(m,slot++,plot,item(Material.PAPER,"§f"+plot.squareFeet()+" ft²",List.of("§7Center X: "+plot.x(),"§7Center Z: "+plot.z())));
        navigation(m,available.size()); p.openInventory(m.inventory);
    }
    private void navigation(Menu m,int total) {
        if(m.page>0) add(m,45,"previous",item(Material.ARROW,"Previous page",List.of()));
        if((m.page+1)*45<total) add(m,53,"next",item(Material.ARROW,"Next page",List.of()));
    }
    private void confirm(Player p,Rules.Plot plot) {
        if(ledger.owners.containsKey(plot.id())) { note(p,"Plot is no longer available."); openLand(p); return; }
        Menu m=menu(MenuType.CONFIRM,9,"Confirm land purchase");
        if(!hub(p.getLocation()))m.localPlot=plot;
        add(m,3,plot,item(Material.EMERALD,"§aPurchase "+Rules.money(plot.price(landRate)),List.of(plot.squareFeet()+" ft²","X: "+plot.x()+"  Z: "+plot.z())));
        add(m,5,"back",item(Material.BARRIER,"§cBack",List.of()));
        p.openInventory(m.inventory);
    }
    private void openMarket(Player p){openMarket(p,0,null);}
    private void openMarket(Player p,int page,Job guild) {
        List<Material> goods=sell.keySet().stream().filter(m->guild==null || guildRate(p,guild,m,false))
            .filter(m->Arrays.stream(p.getInventory().getStorageContents()).anyMatch(i->saleable(i,m)))
            .sorted(java.util.Comparator.comparing(Material::name)).toList();
        page=Math.max(0,Math.min(page,Math.max(0,(goods.size()-1)/45)));
        Menu m=menu(MenuType.MARKET,54,guild==null?"General Store - Sell":guild.hall+" - Sell"); m.page=page;m.guild=guild;int slot=0;
        for(Material mat:goods.subList(Math.min(page*45,goods.size()),Math.min((page+1)*45,goods.size())))
            add(m,slot++,mat,item(mat,"§a"+mat.name().replace('_',' '),List.of("§f"+Rules.money(salePrice(p,guild,mat))+" each","Left: sell 1  Right: sell up to 8","Shift: sell up to 32")));
        navigation(m,goods.size()); p.openInventory(m.inventory);
    }
    private void openPacks(Player p){openPacks(p,0,null);}
    private void openPacks(Player p,int page,Job guild) {
        List<Material> goods=packs.keySet().stream().filter(m->guild==null || guildRate(p,guild,m,true)).sorted(java.util.Comparator.comparing(Material::name)).toList();
        page=Math.max(0,Math.min(page,Math.max(0,(goods.size()-1)/45)));
        Menu m=menu(MenuType.PACKS,54,guild==null?"General Store - Buy":guild.hall+" - Buy"); m.page=page;m.guild=guild;int slot=0;
        for(Material mat:goods.subList(Math.min(page*45,goods.size()),Math.min((page+1)*45,goods.size()))){
            Pack pack=packs.get(mat);
            long price=purchasePrice(p,guild,mat);
            add(m,slot++,mat,item(mat,"§e"+mat.name().replace('_',' '),List.of("Left: "+pack.quantity()+" for "+Rules.money(price),"Right: 1 for "+Rules.money((price+pack.quantity()-1)/pack.quantity()))));
        }
        navigation(m,goods.size()); p.openInventory(m.inventory);
    }
    private boolean saleable(ItemStack stack,Material mat){
        if(stack==null || stack.getType()!=mat)return false;
        // Don't sell damaged equipment or containers carrying goods, nor custom/plugin items.
        ItemMeta meta=stack.getItemMeta();
        if(meta instanceof org.bukkit.inventory.meta.Damageable d && d.hasDamage())return false;
        if(meta instanceof org.bukkit.inventory.meta.BlockStateMeta || meta instanceof org.bukkit.inventory.meta.BundleMeta)return stack.isSimilar(new ItemStack(mat));
        return meta==null || meta.getPersistentDataContainer().isEmpty();
    }
    private boolean allowedMenu(Player p,Menu m){
        if(m.type==MenuType.JOBS || (m.type==MenuType.GUILD && m.choices.containsValue("join")))return true;
        if(m.localPlot==null)return hub(p.getLocation());
        Rules.Plot plot=m.localPlot;Location l=p.getLocation();
        return safeZone(l) && l.getBlockX()>=plot.minX()-5 && l.getBlockX()<=plot.maxX()+5 && l.getBlockZ()>=plot.minZ()-5 && l.getBlockZ()<=plot.maxZ()+5;
    }
    @EventHandler(priority=EventPriority.HIGHEST)
    public void click(InventoryClickEvent e) {
        if(!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p) || !active(p) || !allowedMenu(p,m)) return;
        if(e.getRawSlot()<0 || e.getRawSlot()>=m.inventory.getSize()) return;
        if(!(e.getClick()==ClickType.LEFT || e.getClick()==ClickType.RIGHT || e.getClick()==ClickType.SHIFT_LEFT || e.getClick()==ClickType.SHIFT_RIGHT)) return;
        Object choice=m.choices.get(e.getRawSlot()); if(choice==null) return;
        // Bukkit requires view changes to occur on the next tick.
        Bukkit.getScheduler().runTask(this,()->{
            if(!p.isOnline() || !active(p) || !allowedMenu(p,m) || p.getOpenInventory().getTopInventory().getHolder()!=m) return;
            if(choice instanceof String direction && (direction.equals("next") || direction.equals("previous"))) {
                int next=m.page+(direction.equals("next")?1:-1);
                switch(m.type){case LAND->openLand(p,next);case MARKET->openMarket(p,next,m.guild);case PACKS->openPacks(p,next,m.guild);default->{}}
                return;
            }
            switch(m.type) {
                case LAND -> confirm(p,(Rules.Plot)choice);
                case CONFIRM -> { if(choice instanceof Rules.Plot plot) buyLand(p,plot); else if(m.localPlot!=null)p.closeInventory();else openLand(p); }
                case MARKET -> {if(m.guild==null || hasJob(p,m.guild)){trade(p,(Material)choice,e.isShiftClick()?32:e.isRightClick()?8:1,m.guild);openMarket(p,m.page,m.guild);}}
                case PACKS -> {if(m.guild==null || hasJob(p,m.guild))buyPack(p,(Material)choice,m.guild,e.isRightClick());}
                case JOBS -> {
                    Job selected=(Job)choice;
                    if(hasJob(p,selected) && !hub(p.getLocation()))note(p,"Current job. Visit "+selected.hall+" to trade.");
                    else openGuild(p,selected);
                }
                case GUILD -> {
                    if("back".equals(choice)){jobs(p);return;}
                    if("join".equals(choice)){
                        try{if(ledger.selectJob(p.getUniqueId(),m.guild)){note(p,"You are now a "+m.guild.name());hud(p);}}catch(IOException|RuntimeException ex){note(p,"Could not save job.");getLogger().warning(ex.toString());}
                        if(hub(p.getLocation()))openGuild(p,m.guild);else p.closeInventory();
                    }else if(hasJob(p,m.guild)){
                        if("buy".equals(choice))openPacks(p,0,m.guild);
                        if("sell".equals(choice))openMarket(p,0,m.guild);
                    }
                }
            }
        });
    }
    @EventHandler public void drag(InventoryDragEvent e) { if(e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true); }
    private void buyLand(Player p,Rules.Plot plot) {
        if(ledger.owners.containsKey(plot.id())) { note(p,"Plot already sold."); openLand(p); return; }
        Rules.Account a=account(p); long cost=plot.price(landRate);
        if(a.cents()<cost) { note(p,"Insufficient funds: "+Rules.money(cost)); return; }
        if(save(p,a.change(-cost,"Purchased "+plot.id()),plot.id())) { p.closeInventory(); town.enqueueWall(plot); note(p,"Land purchased! Center X "+plot.x()+" Z "+plot.z()); }
    }
    private void trade(Player p,Material mat,int n,Job guild) {
        ItemStack[] items=p.getInventory().getStorageContents();
        int count=0;
        for(ItemStack stack:items) if(saleable(stack,mat)) count+=stack.getAmount();
        n=Math.min(n,count);
        if(n==0) { note(p,"You have no matching items."); return; }
        long gain=Math.multiplyExact(salePrice(p,guild,mat),n); Rules.Account a=account(p);
        if(gain>Rules.MAX_CENTS-a.cents()) { note(p,"Wallet limit reached."); return; }
        if(!save(p,a.change(gain,"Sold "+n+" "+mat.name()),null)) return;
        int remaining=n;
        for(int i=0;i<items.length && remaining>0;i++) if(saleable(items[i],mat)) {
            int take=Math.min(remaining,items[i].getAmount());
            if(take==items[i].getAmount()) items[i]=null; else items[i].setAmount(items[i].getAmount()-take);
            remaining-=take;
        }
        p.getInventory().setStorageContents(items);
        note(p,"Sold "+n+" for "+Rules.money(gain));
    }
    private void buyPack(Player p,Material mat,Job guild,boolean single) {
        Pack pack=packs.get(mat); Rules.Account a=account(p);
        int quantity=single?1:pack.quantity();
        long whole=purchasePrice(p,guild,mat),price=single?(whole+pack.quantity()-1)/pack.quantity():whole;
        if(a.cents()<price) { note(p,"Insufficient funds."); return; }
        ItemStack plain=new ItemStack(mat); int room=0;
        for(ItemStack i:p.getInventory().getStorageContents()) {
            if(i==null || i.getType().isAir()) room+=mat.getMaxStackSize();
            else if(i.isSimilar(plain)) room+=Math.max(0,mat.getMaxStackSize()-i.getAmount());
        }
        if(room<quantity) { note(p,"Make inventory space."); return; }
        if(!save(p,a.change(-price,"Purchased "+mat.name()),null)) return;
        p.getInventory().addItem(new ItemStack(mat,quantity));
        note(p,"Purchased "+quantity+" for "+Rules.money(price));
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        String name=command.getName().toLowerCase(Locale.ROOT);
        if(!name.equals("economy")){
            if(!(sender instanceof Player p) || !active(p)){sender.sendMessage("Player in the settlement required.");return true;}
            if(name.equals("dismount")){
                if(!p.leaveVehicle())note(p,"No mount to leave.");
                return true;
            }
            if(name.equals("jobs")){jobs(p);return true;}
            if(name.equals("spawn")){
                if(!safeZone(p.getLocation()))note(p,"Cannot use /spawn in the wilderness.");
                else p.teleport(town.spawn());
                return true;
            }
            if(name.equals("wilderness") || name.equals("armory")){
                if(!hasJob(p,Job.WARRIOR)){note(p,"Warriors only.");return true;}
                if(name.equals("wilderness"))p.teleport(town.outpost());else p.teleport(town.armory());
                return true;
            }
            return false;
        }
        if(!(sender instanceof ConsoleCommandSender)) { sender.sendMessage("Teacher console only."); return true; }
        if(!ready) { sender.sendMessage("Economy initialization failed; see logs."); return true; }
        if(args.length==1 && args[0].equalsIgnoreCase("setup")) {
            town.setup();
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
}
