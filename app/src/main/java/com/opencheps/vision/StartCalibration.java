package com.opencheps.vision;

import java.util.Arrays;

/** Estimates separate edge thresholds for light and dark squares from a full initial position. */
public final class StartCalibration {
    public final float[] threshold;
    public final int occupiedMatches, emptyMatches;
    public final boolean accepted;
    private StartCalibration(float[] threshold, int occupiedMatches, int emptyMatches, boolean accepted) {
        this.threshold=threshold; this.occupiedMatches=occupiedMatches;
        this.emptyMatches=emptyMatches; this.accepted=accepted;
    }
    public static StartCalibration evaluate(float[] energy) {
        if (energy == null || energy.length != 64) throw new IllegalArgumentException("64 squares required");
        float[] thresholds=new float[2];
        int occupied=0, empty=0;
        boolean contrast=true;
        for(int p=0;p<2;p++){
            float[] e=new float[16], o=new float[16];
            int ei=0,oi=0;
            for(int i=0;i<64;i++){
                int r=i/8,f=i%8;
                if(((r+f)&1)!=p)continue;
                if(r>=2&&r<=5)e[ei++]=energy[i];else o[oi++]=energy[i];
            }
            Arrays.sort(e); Arrays.sort(o);
            float background=e[13], piece=o[2];
            if(!Float.isFinite(background)||!Float.isFinite(piece)||piece<0.018f||
                    piece-background<0.009f)contrast=false;
            thresholds[p]=Math.max(0.008f,(background+piece)*0.5f);
            for(float v:e)if(v<thresholds[p])empty++;
            for(float v:o)if(v>=thresholds[p])occupied++;
        }
        // Reject empty captures or positions that do not resemble the initial occupancy.
        return new StartCalibration(thresholds,occupied,empty,contrast&&occupied>=30&&empty>=30);
    }
}
