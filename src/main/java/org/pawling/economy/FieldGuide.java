package org.pawling.economy;

import java.io.*;
import java.util.*;
import static java.lang.Math.*;

/** Shared, stable species IDs are also the save format. All combat math uses card HP. */
record FieldGuide(String id,String name,int hp,int power,String fraction,String move,String effect,
                  String charged,String bonus,Habitat home,String mood,String motion,int size,
                  int pace,int jump,int group,String rig,String traits,String colors,String note) {
    enum Habitat {
        BROOK("Forest brook"), POND("Pond"), VERNAL("Vernal pool"), MAPLE("Red maple swamp"),
        SHRUB("Shrub swamp"), FLOOD("Floodplain forest"), UPLAND("Upland woods"),
        MEADOW("Sun meadow"), MARSH("Freshwater marsh"), RIDGE("Rocky ridge");
        final String title;
        Habitat(String title){this.title=title;}
    }
    static Map<String,FieldGuide> load() throws IOException {
        Map<String,FieldGuide> all=new LinkedHashMap<>();
        try(var in=new BufferedReader(new InputStreamReader(Objects.requireNonNull(FieldGuide.class.getResourceAsStream("/swamp.psv")),java.nio.charset.StandardCharsets.UTF_8))){
            for(String line:in.lines().toList()){
                if(line.startsWith("#") || line.isBlank())continue;
                String[] a=line.split("[|]");
                var s=new FieldGuide(a[0],a[1],Integer.parseInt(a[2]),Integer.parseInt(a[3]),a[4],a[5],a[6],a[7],a[8],
                    Habitat.valueOf(a[9]),a[10],a[11],Integer.parseInt(a[12]),Integer.parseInt(a[13]),Integer.parseInt(a[14]),
                    Integer.parseInt(a[15]),a[16],a[17],a[18],a[19]);
                if(all.put(s.id,s)!=null || s.hp<=0 || s.group<1 || a.length!=20)throw new IOException("Invalid form "+line);
            }
        }
        return Collections.unmodifiableMap(all);
    }
    boolean aquatic(){return motion.equals("boat") || motion.equals("swim");}
    boolean flying(){return motion.equals("soar") || motion.equals("fly");}
    boolean mount(){return Set.of("land","boat","soar").contains(motion);}
    double scale(){return size/100.0;}
    int score(){return hp+power*2;}
    int tier(){return hp<=80 && score()<=120?0:score()<=180?1:score()<=260?2:3;}
    String rarity(){return List.of("Common","Uncommon","Rare","Legendary").get(tier());}
    double weight(){return pow(100.0/score(),1.5)/sqrt(group);}
    static int commonPercent(int ball){
        return switch(ball){case 1->45;case 2->65;case 3->85;case 4->100;default->0;};
    }
    double chance(int ball,double health){
        if(health<=0 || ball<1 || ball>4)return 0;
        double difficulty=1+.25*tier()+max(0,hp-80)/200.0;
        return min(1,commonPercent(ball)/100.0*(1+1.75*(1-min(1,health/hp)))/difficulty);
    }
    double ratio(int neighbors,int uses){
        String[] parts=fraction.split("/");
        int den=parts[1].equals("x")?max(1,neighbors):Integer.parseInt(parts[1]);
        if(bonus.equals("tighten"))den=max(1,den-uses);
        return Double.parseDouble(parts[0])/den;
    }
    // North/south valley with two sinuous tributaries, oxbows and drier flanks.
    static double channel(int x,int z){
        double bend=sin(z*.027)*21+sin(z*.008)*39;
        return min(abs(x-55-bend),abs(x+95-bend*.7-32*sin(z*.016)));
    }
    static double ripple(int x,int z){return sin(x*.061+cos(z*.032))+cos(z*.057+sin(x*.039));}
    static Habitat habitat(int x,int z){
        if(Landscape.ridgeBelt(x,z) && Landscape.ridge(x,z)>3)return Habitat.RIDGE;
        if(z< -98 && z>=-198 && abs(x)<65 && Landscape.lake(x,z)<1.08)return Habitat.POND;
        if(z>=-198 && z<=44 && abs(x)<76)return Habitat.MEADOW;
        double river=channel(x,z),r=ripple(x,z);
        if(river<6)return Habitat.BROOK;
        if(river<15)return Habitat.FLOOD;
        double side=abs(x+16*sin(z*.023));
        if(side>155 && sin(side*.036+z*.009)<-.18)return Habitat.RIDGE;
        if(r>1.28)return Habitat.POND;
        if(r< -1.46)return Habitat.VERNAL;
        if(side>125 && r<.63)return Habitat.UPLAND;
        if(r>.83)return Habitat.MARSH;
        if(r<-.7)return Habitat.MAPLE;
        return sin(x*.035+z*.052)>0?Habitat.SHRUB:Habitat.MEADOW;
    }
}
