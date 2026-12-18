package org.pawling.economy;

import java.util.function.Predicate;
import org.bukkit.util.BoundingBox;
import static java.lang.Math.*;

/** Creature feet are the origin. Include the visible body beyond the vanilla pig hitbox. */
final class CreatureSpace {
    static BoundingBox bounds(double x,double y,double z,double scale,boolean riding){
        double radius=max(riding?.31:0,.76*scale);
        return new BoundingBox(x-radius,y+.003,z-radius,x+radius,y+1.32*scale+(riding?1.65:0),z+radius);
    }
    // Short ordinary steps take one query. Do not permit long discontinuous
    // moves, or a fast knockback that ends clear on the far side of a wall.
    static boolean clear(BoundingBox start,double dx,double dy,double dz,Predicate<BoundingBox> open){
        double span=max(abs(dx),max(abs(dy),abs(dz)));
        if(!Double.isFinite(span) || span>8)return false;
        int n=max(1,(int)ceil(span/.22));
        for(int i=1;i<=n;i++){
            double t=(double)i/n;
            if(!open.test(start.clone().shift(dx*t,dy*t,dz*t)))return false;
        }
        return true;
    }
}
