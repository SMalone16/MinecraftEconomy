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
        double crest=56+6*sin(z*.043)+3*sin(z*.11)+north*10;
        double flank=1-abs(abs(x)-crest)/(24-6*north);
        double head=1-abs(z+211+6*cos(x*.076))/26.;
        double mass=clamp(max(flank,head*clamp((100-abs(x))/25.,0.,1.)),0.,1.);
        return mass*(33+(x<0?12:0)+16*north+5*cos(x*.043+z*.12)+3*sin(z*.33+x*.16));
    }
    static boolean ridgeBelt(int x,int z){return abs((long)x)<100 && z>=-244 && z<=240;}
    static int shape(int x,int z,int natural){
        if(town(x,z) || field(x,z) || platform(x,z))return FLOOR;
        double rise=ridgeBelt(x,z)?ridge(x,z):0;
        if(z< -98 && z>=-198 && abs(x)<65 && lake(x,z)<1.15)
            natural=(int)floor(56+9*pow(lake(x,z),2));
        else if(z>=-198 && z<=44 && abs(x)<76)natural=FLOOR;
        if(rise>0)natural=max(natural,FLOOR+(int)round(rise));
        return natural;
    }
}
