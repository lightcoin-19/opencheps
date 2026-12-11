package com.opencheps.vision;
import com.opencheps.util.Side;
import org.junit.Test;
import static org.junit.Assert.*;
public class MoveAnalyzerTest {
    private char[][] start() {
        String[] rows={"rnbqkbnr","pppppppp","........","........","........","........","PPPPPPPP","RNBQKBNR"};
        char[][] b=new char[8][];
        for(int i=0;i<8;i++)b[i]=rows[i].toCharArray();
        return b;
    }
    private char[][] move(char[][] b,int r,int f,int tr,int tf) {
        char[][] n=new char[8][];
        for(int i=0;i<8;i++)n[i]=b[i].clone();
        n[tr][tf]=n[r][f];n[r][f]='.';return n;
    }
    @Test public void validWhitePawn() {
        char[][] b=start(),n=move(b,6,4,4,4);
        assertTrue(MoveAnalyzer.matchesOrdinaryMove(b,n,Side.WHITE,Side.WHITE));
        assertFalse(MoveAnalyzer.matchesOrdinaryMove(b,n,Side.BLACK,Side.WHITE));
    }
    @Test public void recoverBothTurns() {
        char[][] b=start(),n=move(move(b,6,4,4,4),1,4,3,4);
        assertTrue(MoveAnalyzer.matchesTwoMoves(b,n,Side.WHITE,Side.WHITE));
        assertTrue(MoveAnalyzer.matchesTwoMoves(FenBuilder.flip(b),FenBuilder.flip(n),Side.WHITE,Side.BLACK));
    }
    @Test public void rejectImpossibleMove() {
        char[][] b=start(),n=move(b,6,4,3,4);
        assertFalse(MoveAnalyzer.matchesOrdinaryMove(b,n,Side.WHITE,Side.WHITE));
    }
    @Test public void knightAndWrongColour() {
        char[][] b=start(),n=move(b,7,6,5,5);
        assertTrue(MoveAnalyzer.matchesOrdinaryMove(b,n,Side.WHITE,Side.WHITE));
        assertFalse(MoveAnalyzer.matchesOrdinaryMove(b,n,Side.BLACK,Side.WHITE));
    }
}