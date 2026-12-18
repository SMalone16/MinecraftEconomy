package org.pawling.economy;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.entity.minecart.RideableMinecart;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.*;
import org.bukkit.util.Vector;
import static org.pawling.economy.Landscape.*;

/** Private, ephemeral carts. Only the public right of way can issue a ride. */
final class Railway implements Listener {
    private record Ride(Player player,RideableMinecart cart,int direction){}
    private final Map<UUID,Ride> rides=new HashMap<>();
    private final World world;
    private final Swamp game;
    Railway(EconomyPlugin plugin,World world,Swamp game){
        this.world=world;this.game=game;
        game.railway=this;
        Bukkit.getPluginManager().registerEvents(this,plugin);
        Bukkit.getScheduler().runTaskTimer(plugin,this::step,1,1);
    }
    static int direction(int x,int z){
        if(Math.abs((long)z)>END)return 0;
        return x==NORTH?-1:x==SOUTH?1:0;
    }
    boolean board(Player p,Block block){
        int d=direction(block.getX(),block.getZ());
        if(d==0 || block.getY()!=FLOOR+1 || block.getType()!=Material.POWERED_RAIL)return false;
        if(p.isInsideVehicle() || rides.containsKey(p.getUniqueId()))return true;
        if(block.getZ()*d>=END-1){p.sendMessage("End of line • Cross to the opposite track.");return true;}
        Location at=block.getLocation().add(.5,.1,.5);
        if(p.getLocation().distanceSquared(at)>36)return true;
        var cart=world.spawn(at,RideableMinecart.class,c->{
            c.setPersistent(false);c.setInvulnerable(true);c.setMaxSpeed(.4);
        });
        if(!cart.addPassenger(p) || !cart.equals(p.getVehicle())){
            cart.remove();p.sendMessage("Could not board. Try again.");return true;
        }
        rides.put(p.getUniqueId(),new Ride(p,cart,d));
        cart.setVelocity(new Vector(0,0,d*.38));
        p.sendMessage((d<0?"§bNorth • Lake & farms":"§aSouth • Great Swamp")+" §f• Space to step off");
        signal(p,true);
        return true;
    }
    private void signal(Player p,boolean riding){
        p.sendPluginMessage(game.plugin,Swamp.CHANNEL,("!rail"+(riding?1:0)).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    }
    private void step(){
        for(Ride r:List.copyOf(rides.values())){
            Player p=r.player;var c=r.cart;
            if(!p.isOnline() || p.isDead() || !c.isValid() || !c.equals(p.getVehicle()) || !world.equals(p.getWorld())){finish(p,false);continue;}
            if(game.tick%40==0)signal(p,true);
            Location l=c.getLocation();
            if(l.getZ()*r.direction>=END-.7 || Math.abs(l.getY()-67)>1
                || direction(l.getBlockX(),l.getBlockZ())!=r.direction){finish(p,true);continue;}
            if(c.getVelocity().getZ()*r.direction<.33)c.setVelocity(new Vector(0,0,r.direction*.38));
        }
    }
    void finish(Player p,boolean platform){
        Ride r=rides.remove(p.getUniqueId());if(r==null)return;
        Location l=r.cart.getLocation();
        r.cart.eject();r.cart.remove();
        if(p.isOnline()){
            if(game.plugin.isEnabled())signal(p,false);
            if(platform && world.equals(p.getWorld()) && !p.isDead()){
                Location stop=new Location(world,r.direction<0?7.5:15.5,67,Math.clamp(l.getZ(),-END,END),p.getYaw(),p.getPitch());
                p.teleport(stop);
            }
        }
    }
    @EventHandler public void input(PlayerInputEvent e){if(e.getInput().isJump())finish(e.getPlayer(),true);}
    @EventHandler public void quit(PlayerQuitEvent e){finish(e.getPlayer(),false);}
    @EventHandler public void collision(VehicleEntityCollisionEvent e){
        if(e.getVehicle() instanceof RideableMinecart cart && rides.values().stream().anyMatch(r->r.cart.equals(cart)))e.setCancelled(true);
    }
    void stop(){for(Ride r:List.copyOf(rides.values()))finish(r.player,false);}
}
