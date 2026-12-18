package org.pawling.economy;

import java.util.*;
import java.math.BigDecimal;

/** Pure arithmetic and geometry, independent of Bukkit. All money is cents. */
public final class Rules {
    private Rules() {}
    public static final long MAX_CENTS = 100_000_000_000L;
    public static long placementFine(int already, int count, int free, long first, long step) {
        if (already < 0 || count < 0 || free < 0 || first < 0 || step < 0) throw new IllegalArgumentException();
        long total=0;
        for (int i=1;i<=count;i++) {
            long over=(long)already+i-free;
            if (over>0) total=Math.min(MAX_CENTS, total+Math.min(MAX_CENTS, first+Math.min(MAX_CENTS,step*(over-1))));
        }
        return total;
    }
    public static String money(long cents) { return "$"+BigDecimal.valueOf(cents,2).toPlainString(); }
    public static final int MIN=-192, MAX=191;
    public static boolean settlement(int x,int z) { return x>=MIN && x<=MAX && z>=MIN && z<=MAX; }
    public static long labor(long ingredients) { return Math.addExact(ingredients,(ingredients+1)/2); }
    public record Plot(String id,int x,int z,int width,int depth) {
        public Plot(String id,int x,int z,int side) { this(id,x,z,side,side); }
        public Plot { if(width<1 || depth<1 || width>64 || depth>64) throw new IllegalArgumentException("invalid parcel dimensions"); }
        public int minX(){return x-width/2;} public int maxX(){return minX()+width-1;}
        public int minZ(){return z-depth/2;} public int maxZ(){return minZ()+depth-1;}
        public int side(){return width;} // legacy test helper
        public boolean contains(int bx,int bz) {return bx>=minX() && bx<=maxX() && bz>=minZ() && bz<=maxZ();}
        public boolean intersects(Plot p){return minX()<=p.maxX() && maxX()>=p.minX() && minZ()<=p.maxZ() && maxZ()>=p.minZ();}
        public boolean inside(){return settlement(minX(),minZ()) && settlement(maxX(),maxZ());}
        public String directions(int bx,int bz){
            if(contains(bx,bz))return "Arrived • Inside your plot";
            int dx=x-bx,dz=z-bz;
            String east=dx==0?"":Math.abs(dx)+(dx>0?" east":" west");
            String south=dz==0?"":Math.abs(dz)+(dz>0?" south":" north");
            return east+(dx!=0 && dz!=0?" • ":"")+south;
        }
        public int squareFeet() { return Math.multiplyExact(Math.multiplyExact(width,depth),9); }
        public long price(long rate) { return Math.multiplyExact(squareFeet(),rate); }
    }
    /** Twenty-four disjoint plots around the protected settlement, with natural terrain left intact. */
    public static List<Plot> plots(int x,int z) {
        List<Plot> result=new ArrayList<>();
        for(int dz=-2;dz<=2;dz++) for(int dx=-2;dx<=2;dx++) {
            if(dx==0 && dz==0) continue;
            int ring=Math.max(Math.abs(dx),Math.abs(dz));
            int side=ring==1 ? 7 : ((dx+dz)%2==0?15:11);
            result.add(new Plot("plot-"+(result.size()+1),x+dx*32,z+dz*32,side));
        }
        return List.copyOf(result);
    }
    // Preserve the original plot generator for migration only. New lots are
    // deterministic, rectangular, varied, separated, and excluded from existing deeds.
    public static List<Plot> parcels(int townX,int townZ,List<Plot> owned) {
        if(owned.size()>20) throw new IllegalArgumentException("More than 20 existing deeds; use a fresh world or arrange a teacher-approved migration.");
        List<Plot> result=new ArrayList<>(owned);
        Plot town=new Plot("town",townX,townZ,25,25);
        Random rng=new Random(82473L);
        int id=0;
        for(int z:new int[]{-105,-33,33,105}) for(int x:new int[]{-136,-93,95,138,28}) {
            if(result.size()>=20) return List.copyOf(result);
            int n=++id;
            int w=n%4==0?17+2*rng.nextInt(6):7+2*rng.nextInt(4);
            int d=n%4==0?29+2*rng.nextInt(4):15+2*rng.nextInt(5);
            Plot p=new Plot("parcel-"+n,(x==28?31:x)+rng.nextInt(5)-2,z+rng.nextInt(5)-2,w,d);
            if(p.inside() && !p.intersects(town) && (p.minX()>18 || p.maxX() < -18) && result.stream().noneMatch(q->q.intersects(p) || q.id().equals(p.id()))) result.add(p);
        }
        // Fill any slots displaced by legacy deeds with more separated candidate lots.
        for(int z=-150;z<=150 && result.size()<20;z+=30) for(int x=-150;x<=150 && result.size()<20;x+=30){
            Plot p=new Plot("reserve-"+(x+150)+"-"+(z+150),x,z,9,13);
            if(p.inside() && !p.intersects(town) && (p.minX()>18 || p.maxX() < -18) && result.stream().noneMatch(q->q.intersects(p) || q.id().equals(p.id())))result.add(p);
        }
        if(result.size()!=20)throw new IllegalArgumentException("Could not fit twenty parcels without moving existing deeds");
        return List.copyOf(result);
    }
    public record Account(long cents,long day,int placed,Set<UUID> hunted,String last,int lumber) {
        public Account(long cents,long day,int placed,Set<UUID> hunted,String last){this(cents,day,placed,hunted,last,0);}
        public Account harvest(){return new Account(cents,day,placed,hunted,last,Math.addExact(lumber,1));}
        public Account {
            if(cents<0 || cents>MAX_CENTS || day<0 || placed<0 || lumber<0) throw new IllegalArgumentException("invalid account");
            hunted=Set.copyOf(hunted);
        }
        public Account atDay(long current) {
            return current>day?new Account(cents,current,0,Set.of(),last):this;
        }
        public Account change(long delta,String reason) {
            return new Account(Math.addExact(cents,delta),day,placed,hunted,reason,lumber);
        }
        public Account place(int n,long fine) {
            return new Account(cents-fine,day,Math.addExact(placed,n),hunted,fine==0?last:"Construction fine "+money(fine),lumber);
        }
        public Account hunt(UUID animal) {
            Set<UUID> next=new HashSet<>(hunted); next.add(animal);
            return new Account(cents,day,placed,next,last,lumber);
        }
    }
}
