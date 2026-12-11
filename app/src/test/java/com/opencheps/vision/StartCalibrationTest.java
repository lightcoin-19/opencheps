package com.opencheps.vision;
import org.junit.Test;
import static org.junit.Assert.*;

public class StartCalibrationTest {
    private float[] initial() {
        float[] e=new float[64];
        for(int i=0;i<64;i++){
            int r=i/8, f=i%8;
            boolean middle=r>=2&&r<=5;
            e[i]=middle?(((r+f)&1)==0?0.008f:0.018f):(((r+f)&1)==0?0.07f:0.12f);
        }
        return e;
    }
    @Test public void acceptsDifferentBackgrounds(){
        StartCalibration c=StartCalibration.evaluate(initial());
        assertTrue(c.accepted);
        assertEquals(32,c.occupiedMatches);
        assertEquals(32,c.emptyMatches);
        assertTrue(c.threshold[1]>c.threshold[0]);
    }
    @Test public void toleratesSingleUnusualSquare(){
        float[] e=initial();e[0]=0.005f;
        assertTrue(StartCalibration.evaluate(e).accepted);
    }
    @Test public void rejectsBlankCapture(){
        assertFalse(StartCalibration.evaluate(new float[64]).accepted);
    }
    @Test public void rejectsSparsePuzzleAsStartingPosition(){
        float[] e=initial();
        for(int i=0;i<16;i++)e[i]=0.008f;
        assertFalse(StartCalibration.evaluate(e).accepted);
    }
}