package org.pawling.economy;

/** One XP total is the source of truth. Level grows logarithmically with experience. */
final class Growth {
    static final int BASE=5, MAX=30;
    static int threshold(int level){
        return (int)Math.round(180*Math.expm1((Math.clamp(level,BASE,MAX)-BASE)/10.0));
    }
    static int level(int xp){
        int n=Math.clamp(BASE+(int)(10*Math.log1p(Math.max(0,xp)/180.0)),BASE,MAX);
        // Respect integer thresholds even when the exact inverse falls either side of a rounded XP.
        if(n<MAX && xp>=threshold(n+1))n++;
        return n;
    }
    static int wild(double distance){return Math.clamp(BASE+(int)(distance/32),BASE,MAX);}
    static double strength(int level){return 1+(level-BASE)*.04;}
    static int reward(int targetLevel,boolean knockout){return 3+targetLevel/3+(knockout?targetLevel+6:0);}
    static double odds(double rate,boolean boosted){return Math.min(1,rate*(boosted?2:1));}
}
