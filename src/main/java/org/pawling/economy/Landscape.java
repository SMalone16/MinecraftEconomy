package org.pawling.economy;

import static java.lang.Math.*;

/** Coordinates shared by generation, protection, transit and the land office. */
final class Landscape {
    static final int NORTH=9,SOUTH=13,END=158,FLOOR=66;
    static boolean town(int x,int z){return abs((long)x)<=18 && abs((long)z)<=40 || x>=19 && x<=22 && abs((long)z)<=3;}
    static boolean platform(int x,int z){return x>=7 && x<=15 && abs((long)z)<=END+2;}
    static boolean field(int x,int z){return z>=-85 && z<=-52 && (x>=-31 && x<=4 || x>=18 && x<=35);}
    static double lake(int x,int z){
        return hypot((x+13+3*sin(z*.1))/40.,(z+146+2*cos(x*.14))/41.);
    }
    static double ridge(int x,int z){
        double north=clamp((-z-75)/60.,0.,1.);
        // A broader, lower slope with a level approach from Main Street.
        double crest=80+4*sin(z*.035)+north*8;
        double flank=1-abs(abs(x)-crest)/36.;
        double head=1-abs(z+221+4*cos(x*.045))/36.;
        double mass=clamp(max(flank,head*clamp((120-abs(x))/40.,0.,1.)),0.,1.);
        double taper=clamp(min(z+263,258-z)/36.,0.,1.);
        return mass*taper*(24+(x<0?4:0)+5*north+2*cos(x*.036+z*.06));
    }
    static boolean ridgeBelt(int x,int z){return abs((long)x)<130 && z>=-263 && z<=258;}
    static int shape(int x,int z,int natural){
        if(town(x,z) || field(x,z) || platform(x,z))return FLOOR;
        double rise=ridgeBelt(x,z)?ridge(x,z):0;
        if(z< -98 && z>=-198 && abs(x)<65 && lake(x,z)<1.15)
            natural=(int)floor(56+9*pow(lake(x,z),2));
        else if(z>=-198 && z<=44 && abs(x)<76)natural=FLOOR;
        // Blend low riverbeds back down outside the foothills.
        int edge=max(abs(x)-120,abs(z)-42);
        natural=max(natural,FLOOR-max(0,edge));
        if(rise>0)natural=max(natural,FLOOR+(int)round(rise));
        return natural;
    }
}
