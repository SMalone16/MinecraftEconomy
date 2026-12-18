package org.pawling.economy;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.command.*;
import net.kyori.adventure.title.Title;
import net.kyori.adventure.text.format.NamedTextColor;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.concurrent.TimeUnit;
import java.util.*;

public final class EconomyPlugin extends JavaPlugin implements Listener {
    private World world;
    private Ledger ledger;
    private SaveQueue saves;
    private Railway railway;
    private long jobClicks,lastJobMillis;
    private final Map<UUID,long[]> receipts=new HashMap<>();
    private List<Rules.Plot> plots;
    private long start,landRate,firstFine,increment,breakFine;
    private int free,animalLimit,lumberLimit;
    private Town town;
    private final Map<UUID,Rules.Plot> routes=new HashMap<>();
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
    private Swamp swamp;
    boolean protectedMob(Entity e){return town.defender(e)||town.vendor(e)!=null;}
    boolean canTarget(Player p,LivingEntity e){
        return !safeZone(e.getLocation()) || (!barred(p,e.getLocation()) && !(e instanceof Villager));
    }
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

    @Override public org.bukkit.generator.ChunkGenerator getDefaultWorldGenerator(String name,String id){return new Valley();}
    @Override public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this,this);
        // STARTUP exposes the generator before Paper constructs world. Initialize once worlds exist.
        if(!Bukkit.getWorlds().isEmpty())initialize();
    }
    @EventHandler public void loaded(org.bukkit.event.server.ServerLoadEvent e){
        if(world==null)initialize();
    }
    private void initialize(){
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
            stage="Great Swamp";
            swamp=new Swamp(this,world,ledger);
            saves=new SaveQueue(getLogger());
            ledger.queue=swamp.book.queue=saves;
            swamp.start();
            if(town.valley())railway=new Railway(this,world,swamp);
            Bukkit.getScheduler().runTaskTimer(this,()->{
                if(!saves.healthy() && ready){
                    ready=false;
                    getLogger().severe("Saving failed. Closing player access to protect progress. Check disk space and logs.");
                    for(Player p:world.getPlayers())p.kick(Component.text("Save error. Please tell the teacher."));
                }
                receipts.entrySet().removeIf(entry->{
                    long[] receipt=entry.getValue();
                    if(ledger.saved<receipt[0])return false;
                    lastJobMillis=(System.nanoTime()-receipt[1])/1_000_000;
                    Player p=Bukkit.getPlayer(entry.getKey());
                    if(p!=null)note(p,"✓ Job saved • "+(job(p)==null?"No job":job(p).name()));
                    return true;
                });
            },1L,1L);
            stage="HUD scheduler";
            Bukkit.getScheduler().runTaskTimer(this,()->{
                if(!ready) return;
                for(Player player:Bukkit.getOnlinePlayers()) { if(Math.floorMod(player.getEntityId(),20)!=Math.floorMod(Bukkit.getCurrentTick(),20))continue; if(inWorld(player.getWorld())){hud(player);town.showMaps(player);}else town.forget(player); }
            },20L,1L);
            Bukkit.getScheduler().runTaskTimer(this,this::boostTrees,20L,20L);
            Bukkit.getScheduler().runTaskTimer(this,()->{if(ready && !world.getPlayers().isEmpty())town.ensureGolems();},200L,200L);
            ready=true;
            getLogger().info("Minecraft Economy ready. Merchant setup is automatic; economy setup is only an optional console repair command.");
        } catch(Exception ex) {
            getLogger().log(java.util.logging.Level.SEVERE,"Economy initialization failed during "+stage+"; logins locked to protect game state",ex);
        }
    }
    @Override public void onDisable(){ready=false;
        try{if(railway!=null)railway.stop();if(swamp!=null)swamp.stop();if(frontier!=null)frontier.stop();if(town!=null)town.flush();}
        finally{if(saves!=null)saves.close();}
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
    boolean active(Player p) { return ready && inWorld(p.getWorld()); }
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
    boolean hub(Location l) {
        return town.commons(l.getBlockX(),l.getBlockZ());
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
        if(first)p.teleport(town.arrival());
        if(town.valley())p.sendMessage("§bGeneral Store §f• Diner north • Tracks east • Click to ride • Space to exit");
        hud(p);
        p.showTitle(Title.title(Component.text("Settlement",NamedTextColor.GOLD),
            Component.text(job(p)==null?"/jobs to start • /assets for deeds":"/assets for your wallet and deeds")));
        p.sendMessage("§6/assets §fWallet, property and directions   §6/jobs §fJoin free • Leave or switch for $5");
    }
    @EventHandler public void quit(PlayerQuitEvent e) { if(town!=null)town.forget(e.getPlayer()); routes.remove(e.getPlayer().getUniqueId()); displayed.remove(e.getPlayer().getUniqueId()); boards.remove(e.getPlayer().getUniqueId()); }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void breakBlock(BlockBreakEvent e) {
        Player p=e.getPlayer(); if(!inWorld(e.getBlock().getWorld())) return;
        Location l=e.getBlock().getLocation();
        if(!active(p)) { e.setCancelled(true); return; }
        if(town.farm(l)){
            if(farmAccess(p,l) && CROPS.contains(e.getBlock().getType().name()))return;
            e.setCancelled(true);note(p,"Farmers only: harvest crops, not the farm structure.");return;
        }
        if(safeZone(l) && (barred(p,l) || town.unownedMarker(e.getBlock()))) { e.setCancelled(true); note(p,"Protected land. Use /assets to check your boundaries."); return; }
        if(!own(p,l) && lumber(e.getBlock().getType()) && !hasJob(p,Job.LUMBERJACK)) {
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
        if(positions.stream().anyMatch(l->safeZone(l) && barred(p,l))) { e.setCancelled(true); note(p,"Protected land. Use /assets to check your boundaries."); return; }
        Rules.Account a=account(p);
        int governed=(int)positions.stream().filter(l->safeZone(l) && !own(p,l)).count();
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
        if(swamp!=null && swamp.known(e.getEntity()))return;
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
    @EventHandler(ignoreCancelled=true)
    public void bucket(PlayerBucketEmptyEvent e) {
        Location target=e.getBlock().getLocation();
        if(!safeZone(target))return;
        Player p=e.getPlayer();
        if(active(p) && own(p,target) && e.getBucket()!=Material.LAVA_BUCKET)return;
        e.setCancelled(true);
        note(p,"Empty water on your own land. Lava stays in the wilderness.");
    }
    @EventHandler(ignoreCancelled=true)
    public void bucketFill(PlayerBucketFillEvent e) {
        Location source=e.getBlock().getLocation();
        if(!safeZone(source))return;
        Player p=e.getPlayer();
        if(active(p) && town.well(source)){
            Bukkit.getScheduler().runTask(this,()->{
                if(source.getBlock().getType().isAir())source.getBlock().setType(Material.WATER);
            });
            return;
        }
        if(active(p) && !barred(p,source) && !town.unownedMarker(e.getBlock()))return;
        e.setCancelled(true);
        note(p,"Collect water on open land or your own plot.");
    }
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
        if(safeZone(to) && (!safeZone(from) || hub(to) || town.road(to) || !Objects.equals(plotAt(from),plotAt(to)))) e.setCancelled(true);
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
        if(railway!=null && e.getHand()==EquipmentSlot.HAND &&
            (e.getAction()==Action.RIGHT_CLICK_BLOCK || e.getAction()==Action.LEFT_CLICK_BLOCK) && railway.board(p,b)){
            e.setCancelled(true);return;
        }
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && e.getHand()==EquipmentSlot.HAND){
            String counter=town.counter(b);
            if(counter!=null){e.setCancelled(true);openVendor(p,counter);return;}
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
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && barred(p,l)) {
            // Paper distinguishes use of the clicked block from use of the held item.
            // A protected wall can support a placement inside the adjoining deed.
            e.setUseInteractedBlock(Event.Result.DENY);
            Material held=e.getMaterial();
            boolean onDeed=held.isBlock() && own(p,b.getRelative(e.getBlockFace()).getLocation());
            boolean personal=held.isEdible() || held==Material.MILK_BUCKET || held==Material.POTION ||
                held==Material.SHIELD || held==Material.SPYGLASS || held==Material.GOAT_HORN ||
                held==Material.BUCKET || held==Material.WATER_BUCKET || held==Material.FISHING_ROD;
            if(!onDeed && !personal)e.setUseItemInHand(Event.Result.DENY);
            return;
        }
        if(e.getAction()==Action.RIGHT_CLICK_BLOCK && !own(p,l) && e.getItem()!=null) {
            String n=e.getItem().getType().name();
            if(n.endsWith("_HOE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.equals("FLINT_AND_STEEL") || n.equals("FIRE_CHARGE")) e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled=true)
    public void golemSpawn(CreatureSpawnEvent e){
        if(town!=null && e.getEntity() instanceof IronGolem g && town.nearTown(e.getLocation()) && town.full(g))e.setCancelled(true);
    }
    @EventHandler(ignoreCancelled=true)
    public void golemMove(io.papermc.paper.event.entity.EntityMoveEvent e){
        if(town==null || !(e.getEntity() instanceof IronGolem g))return;
        if(town.nearTown(e.getFrom())!=town.nearTown(e.getTo()) && (town.defender(g) || town.nearTown(e.getTo()) && town.full(g)))e.setCancelled(true);
    }
    @EventHandler
    public void loaded(org.bukkit.event.world.EntitiesLoadEvent e){
        if(ready && world.equals(e.getWorld()) && e.getEntities().stream().anyMatch(g->g instanceof IronGolem && (town.defender(g) || town.nearTown(g.getLocation()))))
            Bukkit.getScheduler().runTask(this,()->town.ensureGolems());
    }
    private static final long[] PRICES={600,1200,2400,4800,1500};
    private void frost(Player p){
        Menu m=menu(MenuType.FROST,27,"Frost Mart • "+Rules.money(account(p).cents()));
        String[] tiers={"Copper","Iron","Gold","Diamond"};
        for(int i=0;i<4;i++)add(m,10+i,i,item(Material.SNOWBALL,"§b"+tiers[i]+" Ball • "+Rules.money(PRICES[i]),
            List.of("§7Throw at a wild form","§f"+FieldGuide.commonPercent(i+1)+"% • healthy common")));
        add(m,16,4,item(Material.BLUE_ICE,"§bBlue raspberry ice • $15",List.of("Drink now • 2× catch chance","60 seconds • refreshes duration")));
        p.openInventory(m.inventory);
    }
    private void checkout(Player p,int i){
        Rules.Account a=account(p);
        if(a.cents()<PRICES[i]){note(p,"Insufficient funds.");return;}
        if(i<4 && p.getInventory().firstEmpty()<0 && Arrays.stream(p.getInventory().getStorageContents())
            .noneMatch(t->t!=null && t.isSimilar(swamp.balls[i]) && t.getAmount()<t.getMaxStackSize())){
            note(p,"Make inventory space.");return;
        }
        if(!save(p,a.change(-PRICES[i],"Frost Mart"),null))return;
        if(i==4){p.closeInventory();swamp.journal.drink(p);}
        else{p.getInventory().addItem(swamp.balls[i].clone());frost(p);}
    }
    private void diner(Player p){
        Menu m=menu(MenuType.DINER,27,"Valley Diner");
        int slot=11;
        for(Material mat:List.of(Material.BREAD,Material.BAKED_POTATO,Material.COOKED_CHICKEN,Material.COOKED_BEEF,Material.PUMPKIN_PIE)){
            int n=packs.get(mat).quantity();
            long price=(purchasePrice(p,null,mat)+n-1)/n;
            add(m,slot++,mat,item(mat,"§6"+mat.name().replace('_',' '),List.of("Buy one • "+Rules.money(price))));
        }
        m.inventory.setItem(22,item(Material.GOLD_INGOT,"Wallet "+Rules.money(account(p).cents()),List.of()));
        p.openInventory(m.inventory);
    }
    private void openVendor(Player p,String kind){
        switch(kind){
            case "diner"->diner(p);
            case "swamp"->frost(p);
            case "heal"->swamp.journal.heal(p);
            case "clinic"->note(p,"Use the illuminated counter on the right for free party care.");
            case "well"->note(p,"Use an empty bucket on the water beside this sign.");
            case "land"->openLand(p);
            case "market"->openMarket(p);
            case "supplies"->openPacks(p);
            default->{if(kind.startsWith("job:"))openGuild(p,Job.valueOf(kind.substring(4)));}
        }
    }
    private final Set<UUID> searching=new HashSet<>();
    private void mine(Player p){
        UUID id=p.getUniqueId();
        if(!searching.add(id))return;
        note(p,"Looking for a nearby cave…");
        new CaveSearch(town,world,town.minePad().getBlockX(),town.minePad().getBlockZ(),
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

        Menu m=menu(MenuType.JOBS,18,"Professions • "+Rules.money(account(p).cents()));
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
            add(m,j.ordinal()*2,j,item(icon,(hasJob(p,j)?"§6Current • ":"§a")+j.name(),List.of(perk,"Trade at "+j.hall,hasJob(p,j)?"Manage job":job(p)==null?"Join free":"Switch for $5.00")));
        }
        if(job(p)!=null)quitButton(m,13,p);
        add(m,17,"assets",item(Material.BOOK,"My assets",List.of("Wallet, deeds and directions")));
        p.openInventory(m.inventory);
    }
    private void quitButton(Menu m,int slot,Player p){
        add(m,slot,"quit",item(Material.RED_DYE,"§cQuit "+job(p),List.of("Fee $5.00","Click to review")));
    }
    private void confirmQuit(Player p){
        if(job(p)==null){note(p,"You have no job.");return;}
        Menu m=menu(MenuType.QUIT,9,"Leave "+job(p)+"?");
        m.guild=job(p);
        add(m,3,"confirm",item(Material.RED_DYE,"§cConfirm • Pay $5.00",List.of(
            "Wallet "+Rules.money(account(p).cents()),"You lose your current perks.","Your next job is free.")));
        add(m,5,"cancel",item(Material.ARROW,"Keep my job",List.of()));
        p.openInventory(m.inventory);
    }
    private void changeJob(Player p,Job next,Menu clicked){
        long began=System.nanoTime();
        Ledger.JobResult result;
        boolean paid=job(p)!=null;
        try{result=ledger.changeJob(p.getUniqueId(),next,day());}
        catch(IOException|RuntimeException ex){
            p.sendMessage("Could not save. Your job and wallet are unchanged.");
            getLogger().warning(ex.toString()); return;
        }
        if(result==Ledger.JobResult.SHORT){
            p.sendMessage("You need $5.00 to leave your job. No charge was made.");return;
        }
        if(result!=Ledger.JobResult.CHANGED)return;
        hud(p);
        p.sendMessage((next==null?"You left your job.":"You joined "+next+".")+(paid?" Paid $5.00.":" Joined free."));
        jobClicks++;
        receipts.put(p.getUniqueId(),new long[]{ledger.revision,began});
        Bukkit.getScheduler().runTask(this,()->{
            if(!p.isOnline() || !active(p) || p.getOpenInventory().getTopInventory().getHolder()!=clicked)return;
            if(next==null)jobs(p);else if(hub(p.getLocation()))openGuild(p,next);else p.closeInventory();
        });
    }
    private void openGuild(Player p,Job j){
        Menu m=menu(MenuType.GUILD,9,j.hall);m.guild=j;
        if(!hasJob(p,j)){
            m.expected=job(p);
            for(int slot=2;slot<=6;slot++)add(m,slot,"join",item(Material.EMERALD,"§aBecome "+j.name(),List.of(job(p)==null?"Free first job":"Leave "+job(p)+" • Pay $5.00",job(p)==null?"Click to confirm":"Confirm switch for $5.00")));
            add(m,8,"back",item(Material.ARROW,"Choose another job",List.of()));
        }
        else {
            quitButton(m,4,p);
            add(m,8,"back",item(Material.ARROW,"All jobs",List.of()));
            if(hub(p.getLocation())){
                add(m,2,"sell",item(Material.GOLD_INGOT,"§aSell goods",List.of("+20% guild sale price")));
                add(m,6,"buy",item(Material.CHEST,"§bBuy supplies",List.of("20% guild discount")));
            }else m.inventory.setItem(2,item(Material.COMPASS,"Visit "+j.hall+" to trade",List.of("/spawn from the settlement")));
        }
        p.openInventory(m.inventory);
    }
    private String bounds(Rules.Plot plot){
        return "X "+plot.minX()+" to "+plot.maxX()+" • Z "+plot.minZ()+" to "+plot.maxZ();
    }
    private void assets(Player p){
        UUID id=p.getUniqueId();
        Rules.Account a=account(p);
        List<Rules.Plot> deeds=plots.stream().filter(q->id.equals(ledger.owners.get(q.id()))).toList();
        Menu m=menu(MenuType.ASSETS,45,"My assets • "+deeds.size()+" properties");
        m.inventory.setItem(1,item(Material.GOLD_INGOT,"§aWallet "+Rules.money(a.cents()),List.of(
            "Last entry: "+a.last(),"Land at current rate: "+Rules.money(deeds.stream().mapToLong(q->q.price(landRate)).sum()))));
        add(m,3,"jobs",item(Material.CRAFTING_TABLE,job(p)==null?"Choose a job":"Job • "+job(p),
            List.of("Joining is free","Quitting or switching costs $5.00")));
        m.inventory.setItem(5,item(Material.CLOCK,"Day "+(a.day()+1)+" • Allowances",List.of(
            "Own land: free construction","Open land: "+Math.max(0,free-a.placed())+" free placements left",
            "Next charge: "+Rules.money(Rules.placementFine(a.placed(),1,free,firstFine,increment)),
            "Hunting: "+(hasJob(p,Job.HUNTER)?"Unlimited":a.hunted().size()+"/"+animalLimit),
            "Logging: "+(hasJob(p,Job.LUMBERJACK)?"Unlimited":a.lumber()+"/"+lumberLimit))));
        m.inventory.setItem(7,item(Material.COMPASS,"Find your land",List.of("Select any deed to follow it.","Directions appear in the sidebar.")));
        if(deeds.isEmpty())m.inventory.setItem(22,item(Material.OAK_SIGN,"No property yet",List.of("Visit the Land Office near spawn.","You can also buy from a parcel sign.")));
        Location here=p.getLocation();
        int i=0;
        for(Rules.Plot q:deeds){
            int slot=10+i/7*9+i%7;
            long distance=Math.round(Math.hypot(q.x()-here.getBlockX(),q.z()-here.getBlockZ()));
            add(m,slot,q,item(Material.PAPER,"§e"+q.id()+" • X "+q.x()+"  Z "+q.z(),List.of(
                bounds(q),q.width()+" × "+q.depth()+" blocks • "+q.squareFeet()+" ft²",
                "Land value "+Rules.money(q.price(landRate)),distance+" blocks to center","Click for directions")));
            i++;
        }
        if(routes.containsKey(id))add(m,40,"stop",item(Material.BARRIER,"Stop directions",List.of()));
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
        ItemStack held=p.getInventory().getItemInMainHand();
        if(held.getType().getMaxDurability()>0 && held.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable wear){
            int maximum=wear.hasMaxDamage()?wear.getMaxDamage():held.getType().getMaxDurability();
            lines.add("§eDurability "+Math.max(0,maximum-wear.getDamage())+"/"+maximum);
        }else lines.add("§e/assets §7• §e/jobs");
        if(id.equals(holder))lines.add("§aBuild freely • "+parcel.id());
        else if(!safeZone(loc))lines.add("§cPvP • Items at risk");
        else if(barred(p,loc))lines.add("§cProtected land");
        else lines.add("§fOpen build • "+(a.placed()<free?(free-a.placed())+" free left":
            Rules.money(Rules.placementFine(a.placed(),1,free,firstFine,increment))+" next"));
        Rules.Plot target=routes.get(id);
        if(target!=null){
            lines.add("§e"+target.id()+" • X "+target.x()+" Z "+target.z());
            lines.add("§b"+target.directions(loc.getBlockX(),loc.getBlockZ()));
        }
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
        List<String> prior=displayed.get(id);
        if(prior!=null&&!prior.get(1).equals(lines.get(1)))note(p,"Entering "+land);
        if(lines.equals(displayed.get(id))) return;
        Scoreboard board=boards.computeIfAbsent(id,k->{
            Scoreboard sb=Bukkit.getScoreboardManager().getNewScoreboard();
            Objective ob=sb.registerNewObjective("settlement",Criteria.DUMMY,Component.text("SETTLEMENT",NamedTextColor.GOLD));
            ob.setDisplaySlot(DisplaySlot.SIDEBAR); p.setScoreboard(sb); return sb;
        });
        List<String> old=displayed.put(id,lines);
        if(old!=null) for(String s:old) if(!lines.contains(s)) board.resetScores(s);
        Objective ob=board.getObjective("settlement");
        if(ob!=null) for(int i=0;i<lines.size();i++) if(old==null || old.size()!=lines.size() || !old.get(i).equals(lines.get(i)))ob.getScore(lines.get(i)).setScore(lines.size()-i);
    }
    private enum MenuType { DINER,FROST,LAND,CONFIRM,MARKET,PACKS,GUILD,JOBS,ASSETS,QUIT }
    private static final class Menu implements InventoryHolder {
        final MenuType type; final Map<Integer,Object> choices=new HashMap<>(); Inventory inventory; int page; Job guild,expected; boolean accepted; Rules.Plot localPlot;
        final SaleBatch sales;
        Menu(MenuType type) { this.type=type; sales=type==MenuType.MARKET?new SaleBatch():null; }
        @Override public Inventory getInventory() { return inventory; }
    }
    private Menu menu(MenuType type,int size,String title) {
        Menu m=new Menu(type); m.inventory=Bukkit.createInventory(m,size,Component.text(title)); return m;
    }
    ItemStack item(Material material,String name,List<String> lore) {
        ItemStack i=new ItemStack(material); ItemMeta meta=i.getItemMeta();
        var text=net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection();
        meta.displayName(text.deserialize(name));
        meta.lore(lore.stream().map(text::deserialize).toList());
        i.setItemMeta(meta); return i;
    }
    private void add(Menu menu,int slot,Object choice,ItemStack item) { menu.choices.put(slot,choice); menu.inventory.setItem(slot,item); }
    private void openLand(Player p){openLand(p,0);}
    private void openLand(Player p,int page) {
        List<Rules.Plot> available=plots.stream().filter(plot->!ledger.owners.containsKey(plot.id())).toList();
        Menu m=menu(MenuType.LAND,54,"Land Office"); page=Math.max(0,Math.min(page,Math.max(0,(available.size()-1)/45))); m.page=page;
        int slot=0;
        for(Rules.Plot plot:available.subList(Math.min(page*45,available.size()),Math.min((page+1)*45,available.size())))
            add(m,slot++,plot,item(Material.PAPER,"§f"+plot.squareFeet()+" ft²",List.of("§7Center X: "+plot.x(),"§7Center Z: "+plot.z(),bounds(plot),"Price "+Rules.money(plot.price(landRate)))));
        navigation(m,available.size()); add(m,49,"assets",item(Material.BOOK,"My properties",List.of("Review deeds and directions")));p.openInventory(m.inventory);
    }
    private void navigation(Menu m,int total) {
        m.inventory.setItem(47,item(Material.PAPER,"Page "+(m.page+1)+" / "+Math.max(1,(total+44)/45),List.of(total+" listings")));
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
        List<Material> goods=Arrays.stream(p.getInventory().getStorageContents())
            .filter(Objects::nonNull).filter(i->sell.containsKey(i.getType()) && saleable(i,i.getType()))
            .map(ItemStack::getType).distinct().filter(m->guild==null || guildRate(p,guild,m,false))
            .sorted(java.util.Comparator.comparing(Material::name)).toList();
        page=Math.max(0,Math.min(page,Math.max(0,(goods.size()-1)/45)));
        Menu m=menu(MenuType.MARKET,54,guild==null?"General Store - Sell":guild.hall+" - Sell"); m.page=page;m.guild=guild;int slot=0;
        if(goods.isEmpty())m.inventory.setItem(22,item(Material.BOOK,"Nothing to sell here",
            List.of("Bring plain, undamaged items.","Try the general store for non-guild goods.")));
        for(Material mat:goods.subList(Math.min(page*45,goods.size()),Math.min((page+1)*45,goods.size())))
            add(m,slot++,mat,item(mat,"§a"+mat.name().replace('_',' '),List.of("§f"+Rules.money(salePrice(p,guild,mat))+" each","Left: sell 1  Right: sell up to 8","Shift: sell up to 32")));
        navigation(m,goods.size());
        m.inventory.setItem(49,item(Material.GOLD_INGOT,"Wallet "+Rules.money(account(p).cents()),List.of("Prices include any guild bonus.")));
        p.openInventory(m.inventory);
    }
    private static final List<Material> ESSENTIALS=List.of(
        Material.BUCKET,Material.WATER_BUCKET,Material.WOODEN_PICKAXE,Material.STONE_PICKAXE,
        Material.COPPER_PICKAXE,Material.IRON_PICKAXE,Material.GOLDEN_PICKAXE,
        Material.DIAMOND_PICKAXE,Material.NETHERITE_PICKAXE);
    private void openPacks(Player p){openPacks(p,0,null);}
    private void openPacks(Player p,int page,Job guild) {
        List<Material> goods=packs.keySet().stream().filter(m->guild==null || guildRate(p,guild,m,true))
            .sorted(java.util.Comparator.<Material>comparingInt(mat->{
                int rank=ESSENTIALS.indexOf(mat);
                return rank<0?ESSENTIALS.size():rank;
            }).thenComparing(Material::name)).toList();
        page=Math.max(0,Math.min(page,Math.max(0,(goods.size()-1)/45)));
        Menu m=menu(MenuType.PACKS,54,guild==null?"General Store - Buy":guild.hall+" - Buy"); m.page=page;m.guild=guild;int slot=0;
        for(Material mat:goods.subList(Math.min(page*45,goods.size()),Math.min((page+1)*45,goods.size()))){
            Pack pack=packs.get(mat);
            long price=purchasePrice(p,guild,mat);
            add(m,slot++,mat,item(mat,"§e"+mat.name().replace('_',' '),pack.quantity()==1?List.of("Buy one • "+Rules.money(price)):List.of("Left: "+pack.quantity()+" for "+Rules.money(price),"Right: 1 for "+Rules.money((price+pack.quantity()-1)/pack.quantity()))));
        }
        if(guild==null){
            add(m,48,30,swamp.menus.tonic(30));
            add(m,50,80,swamp.menus.tonic(80));
        }
        navigation(m,goods.size());
        m.inventory.setItem(49,item(Material.GOLD_INGOT,"Wallet "+Rules.money(account(p).cents()),List.of("Prices include any guild bonus.")));
        p.openInventory(m.inventory);
    }
    private boolean saleable(ItemStack stack,Material mat){
        if(stack==null || stack.getType()!=mat)return false;
        // Use component-aware equality so named, enchanted, damaged or filled items stay put.
        return stack.isSimilar(new ItemStack(mat));
    }
    private boolean allowedMenu(Player p,Menu m){
        if(m.type==MenuType.JOBS || m.type==MenuType.ASSETS || m.type==MenuType.QUIT || m.type==MenuType.GUILD)return true;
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
        if(m.type==MenuType.MARKET && choice instanceof Material){
            if(m.sales.add(e.getRawSlot(),e.isShiftClick()?32:e.isRightClick()?8:1))
                Bukkit.getScheduler().runTask(this,()->settleSales(p,m));
            return;
        }
        // Accept a validated intent now. Only defer inventory operations.
        if(m.type==MenuType.GUILD && "join".equals(choice) || m.type==MenuType.QUIT && "confirm".equals(choice)){
            if(m.accepted)return;
            boolean join=m.type==MenuType.GUILD;
            if(job(p)!=(join?m.expected:m.guild)){note(p,"Job changed. Reopen /jobs.");return;}
            m.accepted=true;
            changeJob(p,join?m.guild:null,m);
            return;
        }
        // Bukkit requires view changes to occur on the next tick.
        Bukkit.getScheduler().runTask(this,()->{
            if(!p.isOnline() || !active(p) || !allowedMenu(p,m) || p.getOpenInventory().getTopInventory().getHolder()!=m) return;
            if(choice instanceof String direction && (direction.equals("next") || direction.equals("previous"))) {
                int next=m.page+(direction.equals("next")?1:-1);
                switch(m.type){case LAND->openLand(p,next);case MARKET->openMarket(p,next,m.guild);case PACKS->openPacks(p,next,m.guild);default->{}}
                return;
            }
            switch(m.type) {
                case FROST -> checkout(p,(Integer)choice);
                case LAND -> {if("assets".equals(choice))assets(p);else confirm(p,(Rules.Plot)choice);}
                case CONFIRM -> { if(choice instanceof Rules.Plot plot) buyLand(p,plot); else if(m.localPlot!=null)p.closeInventory();else openLand(p); }
                case DINER -> {
                    buyPack(p,(Material)choice,null,true);
                    m.inventory.setItem(22,item(Material.GOLD_INGOT,"Wallet "+Rules.money(account(p).cents()),List.of()));
                }
                case PACKS -> {
                    if(choice instanceof Integer hp && m.guild==null){
                        long price=hp*50L;
                        Rules.Account a=account(p);
                        if(a.cents()<price || p.getInventory().firstEmpty()<0){note(p,"Check funds and free inventory space.");return;}
                        if(save(p,a.change(-price,"Swamp tonic"),null))p.getInventory().addItem(swamp.menus.tonic(hp));
                        openPacks(p,m.page,null);
                    }else if(m.guild==null || hasJob(p,m.guild))buyPack(p,(Material)choice,m.guild,e.isRightClick());}
                case ASSETS -> {
                    if(choice instanceof Rules.Plot plot && p.getUniqueId().equals(ledger.owners.get(plot.id()))){
                        routes.put(p.getUniqueId(),plot);p.closeInventory();hud(p);
                        p.sendMessage("Tracking "+plot.id()+" • "+bounds(plot)+" • /assets to stop");
                    }else if("stop".equals(choice)){routes.remove(p.getUniqueId());p.closeInventory();hud(p);}
                    else if("jobs".equals(choice))jobs(p);
                }
                case QUIT -> {
                    jobs(p);
                }
                case JOBS -> {
                    if("quit".equals(choice))confirmQuit(p);
                    else if("assets".equals(choice))assets(p);
                    else openGuild(p,(Job)choice);
                }
                case GUILD -> {
                    if("back".equals(choice)){jobs(p);return;}
                    if("quit".equals(choice)){confirmQuit(p);return;}
                    if(hasJob(p,m.guild) && hub(p.getLocation())){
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
        if(save(p,a.change(-cost,"Purchased "+plot.id()),plot.id())) {
            p.closeInventory();town.enqueueWall(plot);swamp.menus.furnish(plot);routes.put(p.getUniqueId(),plot);hud(p);
            p.sendMessage("§aPurchased "+plot.id()+" • Center X "+plot.x()+" Z "+plot.z());
            p.sendMessage(bounds(plot)+" • Build free inside these boundaries. /assets for directions.");
        }
    }
    private void settleSales(Player p,Menu m){
        var batch=m.sales.drain();
        if(!p.isOnline() || !active(p) || !allowedMenu(p,m) || p.getOpenInventory().getTopInventory().getHolder()!=m
            || m.guild!=null && !hasJob(p,m.guild))return;
        // Stage withdrawals on copies. Commit the wallet once, then touch only changed slots.
        ItemStack[] items=p.getInventory().getStorageContents();
        BitSet changed=new BitSet(items.length);
        Map<Integer,Integer> left=new HashMap<>();
        long gain=0; int total=0;
        for(var request:batch.entrySet()){
            if(!(m.choices.get(request.getKey()) instanceof Material mat))continue;
            int wanted=request.getValue(),sold=0,available=0;
            for(int i=0;i<items.length;i++){
                ItemStack stack=items[i];
                if(!saleable(stack,mat))continue;
                available+=stack.getAmount();
                int take=Math.min(wanted-sold,stack.getAmount());
                if(take==0)continue;
                items[i]=take==stack.getAmount()?null:stack.asQuantity(stack.getAmount()-take);
                changed.set(i);
                sold+=take;
            }
            left.put(request.getKey(),available-sold);
            gain=Math.addExact(gain,Math.multiplyExact(salePrice(p,m.guild,mat),sold));
            total+=sold;
        }
        if(total==0){note(p,"No matching items left.");return;}
        Rules.Account a=account(p);
        if(gain>Rules.MAX_CENTS-a.cents()){note(p,"Wallet limit reached.");return;}
        if(!save(p,a.change(gain,"Sold "+total+" items"),null))return;
        for(int i=changed.nextSetBit(0);i>=0;i=changed.nextSetBit(i+1))p.getInventory().setItem(i,items[i]);
        for(var entry:left.entrySet())if(entry.getValue()==0){
            m.choices.remove(entry.getKey());
            m.inventory.setItem(entry.getKey(),null);
        }
        m.inventory.setItem(49,item(Material.GOLD_INGOT,"Wallet "+Rules.money(account(p).cents()),List.of("Prices include any guild bonus.")));
        note(p,"Sold "+total+" for "+Rules.money(gain));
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
        if(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m && m.type==MenuType.PACKS)
            m.inventory.setItem(49,item(Material.GOLD_INGOT,"Wallet "+Rules.money(account(p).cents()),List.of("Last purchase "+Rules.money(price))));
    }
    // Run once at the end of class. Keep the snapshot on one tick so an item
    // cannot move between two players while the exporter reads their files.
    private void exportClass() throws IOException, InterruptedException {
        String root=System.getenv("TIGERCRAFT_ROOT");
        if(root==null)throw new IOException("Start Economy with the TigerCraft launcher");
        if(!ready || !saves.healthy())throw new IOException("Economy storage is not ready");
        for(Player p:Bukkit.getOnlinePlayers()){
            if(!ledger.accounts.containsKey(p.getUniqueId()))throw new IOException("Player without an account");
            p.closeInventory();
            Path file=world.getWorldFolder().toPath().resolve("playerdata/"+p.getUniqueId()+".dat");
            Object previous=Files.exists(file)?Files.readAttributes(file,BasicFileAttributes.class).fileKey():null;
            p.saveData();
            // Paper logs a failed write instead of throwing. On Codespaces the
            // temp-file replacement must have produced a new inode.
            if(!Files.isRegularFile(file) || (previous!=null && previous.equals(Files.readAttributes(file,BasicFileAttributes.class).fileKey())))
                throw new IOException("Paper did not replace the player file for "+p.getName());
        }
        for(var body:List.copyOf(swamp.out.values()))swamp.sync(body);
        saves.flush();
        if(!swamp.locked.isEmpty() || ledger.saved!=ledger.revision)
            throw new IOException("Uncommitted account or companion data");
        var process=new ProcessBuilder("node","tigercraft/progress.mjs","--checkpoint",
            Path.of("").toAbsolutePath().toString()).directory(Path.of(root).toFile()).inheritIO().start();
        try{
            if(!process.waitFor(12,TimeUnit.SECONDS))throw new IOException("Export timed out");
            if(process.exitValue()!=0)throw new IOException("See the exporter error above");
        }finally{if(process.isAlive())process.destroyForcibly();}
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args) {
        String name=command.getName().toLowerCase(Locale.ROOT);
        if(name.equals("save")){
            if(!(sender instanceof ConsoleCommandSender)){sender.sendMessage("Teacher console only.");return true;}
            if(args.length!=0)return false;
            try{
                exportClass();
                sender.sendMessage("Saved class.tcsave. You can now type stop.");
            }catch(InterruptedException ex){
                Thread.currentThread().interrupt();
                sender.sendMessage("Save interrupted. Keep this session.");
            }catch(IOException | RuntimeException ex){
                sender.sendMessage("Save failed. Keep this session. "+ex.getMessage());
            }
            return true;
        }
        if(!name.equals("economy")){
            if(!(sender instanceof Player p) || !active(p)){sender.sendMessage("Player in the settlement required.");return true;}
            if(name.equals("creatures")){swamp.menus.open(p,null,0);return true;}
            if(name.equals("dismount")){
                if(!p.leaveVehicle())note(p,"No mount to leave.");
                return true;
            }
            if(name.equals("assets")){assets(p);return true;}
            if(name.equals("quitjob") || (name.equals("jobs") && args.length>0 && args[0].equalsIgnoreCase("quit"))){confirmQuit(p);return true;}
            if(name.equals("jobs")){jobs(p);return true;}
            if(name.equals("spawn")){
                if(!safeZone(p.getLocation()))note(p,"Cannot use /spawn in the wilderness.");
                else p.teleport(town.arrival());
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
        if(args.length==1 && args[0].equalsIgnoreCase("perf")){
            sender.sendMessage(String.format(Locale.ROOT,"TPS %.1f MSPT %.1f max ping %d ms • loaded chunks %d • %s • jobs %d last save %d ms • %s",
                Bukkit.getTPS()[0],Bukkit.getAverageTickTime(),world.getPlayers().stream().mapToInt(Player::getPing).max().orElse(0),
                world.getLoadedChunks().length,swamp.metrics()+" "+town.surveyStatus(),jobClicks,lastJobMillis,saves.status()));
            return true;
        }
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
