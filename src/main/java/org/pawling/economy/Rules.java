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
    public record Plot(String id,int x,int z,int side) {
        public Plot { if(side<1 || side%2==0) throw new IllegalArgumentException("odd side required"); }
        public boolean contains(int bx,int bz) {
            return Math.abs((long)bx-x)<=side/2 && Math.abs((long)bz-z)<=side/2;
        }
        public int squareFeet() { return Math.multiplyExact(Math.multiplyExact(side,side),9); }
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
    public record Account(long cents,long day,int placed,Set<UUID> hunted,String last) {
        public Account {
            if(cents<0 || cents>MAX_CENTS || day<0 || placed<0) throw new IllegalArgumentException("invalid account");
            hunted=Set.copyOf(hunted);
        }
        public Account atDay(long current) {
            return current>day?new Account(cents,current,0,Set.of(),last):this;
        }
        public Account change(long delta,String reason) {
            return new Account(Math.addExact(cents,delta),day,placed,hunted,reason);
        }
        public Account place(int n,long fine) {
            return new Account(cents-fine,day,Math.addExact(placed,n),hunted,fine==0?last:"Construction fine "+money(fine));
        }
        public Account hunt(UUID animal) {
            Set<UUID> next=new HashSet<>(hunted); next.add(animal);
            return new Account(cents,day,placed,next,last);
        }
    }
}
