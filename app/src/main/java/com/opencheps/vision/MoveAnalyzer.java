package com.opencheps.vision;

import com.opencheps.util.Side;

import java.util.ArrayList;
import java.util.List;

public class MoveAnalyzer {

    public enum Kind { NONE, QUIET, CAPTURE, CASTLE, EN_PASSANT, PROMOTION, UNKNOWN }

    public static class Result {
        public final Kind kind;
        public final Side mover;
        public final int changeCount;
        public Result(Kind kind, Side mover, int changeCount) {
            this.kind = kind; this.mover = mover; this.changeCount = changeCount;
        }
    }

    public static Result analyze(char[][] prev, char[][] curr) {
        if (prev == null || curr == null) return new Result(Kind.UNKNOWN, null, 0);

        List<int[]> emptied = new ArrayList<>();
        List<int[]> filled = new ArrayList<>();
        List<int[]> replaced = new ArrayList<>();
        int changes = 0;

        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                char p = prev[r][f] == 0 ? '.' : prev[r][f];
                char c = curr[r][f] == 0 ? '.' : curr[r][f];
                if (p == c) continue;
                changes++;
                if (p == '.' && c != '.') filled.add(new int[]{r, f, c});
                else if (p != '.' && c == '.') emptied.add(new int[]{r, f, p});
                else replaced.add(new int[]{r, f, p, c});
            }
        }

        if (changes == 0) return new Result(Kind.NONE, null, 0);

        if (emptied.size() == 1 && filled.size() == 1 && replaced.isEmpty()) {
            char piece = (char) emptied.get(0)[2];
            char dest  = (char) filled.get(0)[2];
            Side mover = Character.isUpperCase(piece) ? Side.WHITE : Side.BLACK;
            if (Character.isUpperCase(piece) != Character.isUpperCase(dest)) {
                return new Result(Kind.UNKNOWN, null, changes);
            }
            boolean isPromotion = (Character.toLowerCase(piece) == 'p'
                    && Character.toLowerCase(dest) != 'p');
            return new Result(isPromotion ? Kind.PROMOTION : Kind.QUIET, mover, changes);
        }

        if (emptied.size() == 1 && filled.isEmpty() && replaced.size() == 1) {
            char attacker = (char) emptied.get(0)[2];
            int[] rep = replaced.get(0);
            char victim   = (char) rep[2];
            char newPiece = (char) rep[3];
            Side mover = Character.isUpperCase(attacker) ? Side.WHITE : Side.BLACK;
            boolean attackerIsWhite = Character.isUpperCase(attacker);
            boolean victimIsWhite   = Character.isUpperCase(victim);
            boolean newIsWhite      = Character.isUpperCase(newPiece);
            if (attackerIsWhite == victimIsWhite) return new Result(Kind.UNKNOWN, null, changes);
            if (newIsWhite != attackerIsWhite)    return new Result(Kind.UNKNOWN, null, changes);
            boolean isPromotion = (Character.toLowerCase(attacker) == 'p'
                    && Character.toLowerCase(newPiece) != 'p');
            return new Result(isPromotion ? Kind.PROMOTION : Kind.CAPTURE, mover, changes);
        }

        if (emptied.size() == 2 && filled.size() == 1 && replaced.isEmpty()) {
            char p1 = (char) emptied.get(0)[2];
            char p2 = (char) emptied.get(1)[2];
            char dest = (char) filled.get(0)[2];
            if (Character.toLowerCase(p1) == 'p' && Character.toLowerCase(p2) == 'p'
                    && Character.toLowerCase(dest) == 'p'
                    && Character.isUpperCase(p1) != Character.isUpperCase(p2)) {
                Side mover = Character.isUpperCase(dest) ? Side.WHITE : Side.BLACK;
                return new Result(Kind.EN_PASSANT, mover, changes);
            }
            return new Result(Kind.UNKNOWN, null, changes);
        }

        if (emptied.size() == 2 && filled.size() == 2 && replaced.isEmpty()) {
            char a = (char) emptied.get(0)[2];
            char b = (char) emptied.get(1)[2];
            char c = (char) filled.get(0)[2];
            char d = (char) filled.get(1)[2];
            if (Character.isUpperCase(a) == Character.isUpperCase(b)
                    && Character.isUpperCase(c) == Character.isUpperCase(d)
                    && Character.isUpperCase(a) == Character.isUpperCase(c)
                    && hasPiece(a, b, 'k') && hasPiece(a, b, 'r')
                    && hasPiece(c, d, 'k') && hasPiece(c, d, 'r')) {
                Side mover = Character.isUpperCase(a) ? Side.WHITE : Side.BLACK;
                return new Result(Kind.CASTLE, mover, changes);
            }
        }

        return new Result(Kind.UNKNOWN, null, changes);
    }

    // Recover ordinary moves when a pair of successive moves was captured in one frame.
    // Exact board matching only: never infer the side to move from a guess.
    public static boolean matchesTwoMoves(char[][] prev, char[][] curr, Side first, Side perspective) {
        if (prev == null || curr == null || first == null || perspective == null) return false;
        int differences = 0;
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++)
            if (prev[r][f] != curr[r][f]) differences++;
        if (differences < 2 || differences > 4) return false;
        Side second = first == Side.WHITE ? Side.BLACK : Side.WHITE;
        for (char[][] intermediate : ordinaryMoves(prev, first, perspective)) {
            for (char[][] end : ordinaryMoves(intermediate, second, perspective)) {
                if (java.util.Arrays.deepEquals(end, curr)) return true;
            }
        }
        return false;
    }

    public static boolean matchesOrdinaryMove(char[][] prev, char[][] curr, Side mover, Side perspective) {
        if (prev == null || curr == null || mover == null || perspective == null) return false;
        for (char[][] next : ordinaryMoves(prev, mover, perspective))
            if (java.util.Arrays.deepEquals(next, curr)) return true;
        return false;
    }

    private static List<char[][]> ordinaryMoves(char[][] board, Side side, Side perspective) {
        List<char[][]> out = new ArrayList<>();
        boolean white = side == Side.WHITE;
        int pawnDir = side == perspective ? -1 : 1;
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) {
            char p = board[r][f];
            if (p == '.' || p == 0 || Character.isUpperCase(p) != white) continue;
            for (int tr = 0; tr < 8; tr++) for (int tf = 0; tf < 8; tf++) {
                char target = board[tr][tf];
                if (target != '.' && target != 0 &&
                        (Character.isUpperCase(target) == white || Character.toLowerCase(target) == 'k')) continue;
                if (!geometry(board, r, f, tr, tf, pawnDir, false)) continue;
                char[][] next = copy(board);
                next[r][f] = '.';
                if (Character.toLowerCase(p) == 'p' && (tr == 0 || tr == 7)) {
                    for (char promotion : new char[]{'q','r','b','n'}) {
                        char[][] promoted = copy(next);
                        promoted[tr][tf] = white ? Character.toUpperCase(promotion) : promotion;
                        if (kingSafe(promoted, side, perspective)) out.add(promoted);
                    }
                } else {
                    next[tr][tf] = p;
                    if (kingSafe(next, side, perspective)) out.add(next);
                }
            }
        }
        return out;
    }

    private static char[][] copy(char[][] b) {
        char[][] result = new char[8][];
        for (int r = 0; r < 8; r++) result[r] = b[r].clone();
        return result;
    }

    private static boolean geometry(char[][] b, int r, int f, int tr, int tf, int pawnDir, boolean attack) {
        int dr = tr-r, df = tf-f, ar = Math.abs(dr), af = Math.abs(df);
        if (ar == 0 && af == 0) return false;
        switch (Character.toLowerCase(b[r][f])) {
            case 'p':
                if (attack) return dr == pawnDir && af == 1;
                boolean empty = b[tr][tf] == '.' || b[tr][tf] == 0;
                if (af == 1 && dr == pawnDir) return !empty;
                if (df != 0 || !empty) return false;
                if (dr == pawnDir) return true;
                return dr == 2*pawnDir && r == (pawnDir == -1 ? 6 : 1)
                        && (b[r+pawnDir][f] == '.' || b[r+pawnDir][f] == 0);
            case 'n': return ar*af == 2;
            case 'k': return Math.max(ar,af) == 1;
            case 'b': if (ar != af) return false; break;
            case 'r': if (dr != 0 && df != 0) return false; break;
            case 'q': if (ar != af && dr != 0 && df != 0) return false; break;
            default: return false;
        }
        int sr = Integer.signum(dr), sf = Integer.signum(df);
        for (int rr = r+sr, ff = f+sf; rr != tr || ff != tf; rr += sr, ff += sf)
            if (b[rr][ff] != '.' && b[rr][ff] != 0) return false;
        return true;
    }

    private static boolean kingSafe(char[][] b, Side side, Side perspective) {
        char king = side == Side.WHITE ? 'K' : 'k';
        int kr = -1, kf = -1;
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++)
            if (b[r][f] == king) { kr = r; kf = f; }
        if (kr < 0) return false;
        boolean enemyWhite = side != Side.WHITE;
        int enemyPawnDir = side == perspective ? 1 : -1;
        for (int r = 0; r < 8; r++) for (int f = 0; f < 8; f++) {
            char p = b[r][f];
            if (p == '.' || p == 0 || Character.isUpperCase(p) != enemyWhite) continue;
            if (geometry(b,r,f,kr,kf,enemyPawnDir,true)) return false;
        }
        return true;
    }

    private static boolean hasPiece(char a, char b, char piece) {
        char lp = Character.toLowerCase(piece);
        return Character.toLowerCase(a) == lp || Character.toLowerCase(b) == lp;
    }
}
