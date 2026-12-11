package com.opencheps.engine;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.util.Log;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

public class StockfishEngine {

    public static class Pv {
        public final String uci;
        public final int cp;
        public final boolean mate;
        public Pv(String uci, int cp, boolean mate) {
            this.uci = uci; this.cp = cp; this.mate = mate;
        }
    }

    private static final String TAG = "OC/Engine";

    private Process proc;
    private BufferedWriter in;
    private BufferedReader out;
    private volatile boolean ready;
    private volatile int currentMultiPv = 0;

    public synchronized void start(Context ctx) throws Exception {
        if (ready) return;
        ApplicationInfo ai = ctx.getApplicationInfo();
        File bin = new File(ai.nativeLibraryDir, "libstockfish.so");
        if (!bin.exists()) {
            throw new RuntimeException("Stockfish native lib missing at " + bin);
        }

        ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath());
        pb.redirectErrorStream(true);
        pb.directory(ctx.getFilesDir());
        proc = pb.start();

        in = new BufferedWriter(new OutputStreamWriter(proc.getOutputStream()));
        out = new BufferedReader(new InputStreamReader(proc.getInputStream()));

        send("uci");
        waitFor("uciok", 6000);
        send("setoption name Threads value " + Math.max(1, Math.min(4, com.opencheps.util.Prefs.get(ctx).getInt("engine_threads", 2))));
        send("setoption name Hash value " + Math.max(16, Math.min(128, com.opencheps.util.Prefs.get(ctx).getInt("engine_hash", 48))));
        send("setoption name Move Overhead value 100");
        send("setoption name UCI_LimitStrength value false");
        send("setoption name Ponder value false");
        setMultiPv(3);
        send("isready");
        waitFor("readyok", 6000);
        ready = true;
        Log.i(TAG, "Stockfish 18 ready: " + bin.getAbsolutePath());
    }

    private void setMultiPv(int n) throws Exception {
        if (n != currentMultiPv) {
            send("setoption name MultiPV value " + n);
            currentMultiPv = n;
        }
    }

    public synchronized List<Pv> topMoves(String fen, int movetimeMs, int multiPv) throws Exception {
        if (!ready) throw new IllegalStateException("engine not started");
        setMultiPv(multiPv);
        send("ucinewgame");
        send("position fen " + fen);
        send("go movetime " + movetimeMs);

        String[] bestByIdx = new String[multiPv + 1];
        int[] cpByIdx = new int[multiPv + 1];
        boolean[] mateByIdx = new boolean[multiPv + 1];

        String line;
        while ((line = out.readLine()) != null) {
            if (line.startsWith("bestmove")) break;
            if (!line.startsWith("info ") || !line.contains(" pv ")) continue;
            int idx = 1; int cp = 0; boolean mate = false;
            String[] tok = line.split("\\s+");
            String pvMove = null;
            for (int i = 0; i < tok.length - 1; i++) {
                switch (tok[i]) {
                    case "multipv": idx = parseSafe(tok[i + 1], 1); break;
                    case "cp":      cp  = parseSafe(tok[i + 1], 0); break;
                    case "mate":    int m = parseSafe(tok[i + 1], 0);
                                    mate = true;
                                    cp = m > 0 ? 100000 - m : -100000 - m;
                                    break;
                    case "pv":      pvMove = tok[i + 1]; break;
                    default: break;
                }
            }
            if (pvMove != null && idx >= 1 && idx <= multiPv) {
                bestByIdx[idx] = pvMove;
                cpByIdx[idx] = cp;
                mateByIdx[idx] = mate;
            }
        }
        List<Pv> result = new ArrayList<>();
        for (int i = 1; i <= multiPv; i++) {
            if (bestByIdx[i] != null) result.add(new Pv(bestByIdx[i], cpByIdx[i], mateByIdx[i]));
        }
        return result;
    }

    // Offline replay from the normal initial position. Stockfish supplies legal moves
    // and FEN; no screen access or network connection is involved.
    public synchronized String replay(java.util.List<String> moves) throws Exception {
        if (!ready) throw new IllegalStateException("engine not started");
        StringBuilder history = new StringBuilder();
        for (String token : moves) {
            send("position startpos" + (history.length() == 0 ? "" : " moves" + history));
            String fen = readFen();
            send("go perft 1");
            List<String> legal = new ArrayList<>();
            String line;
            while ((line = out.readLine()) != null) {
                if (line.matches("[a-h][1-8][a-h][1-8][qrbn]?:\\s*\\d+"))
                    legal.add(line.substring(0, line.indexOf(':')));
                if (line.startsWith("Nodes searched:")) break;
            }
            String move = resolveNotation(token, legal, fen);
            history.append(" ").append(move);
        }
        send("position startpos" + (history.length() == 0 ? "" : " moves" + history));
        return readFen();
    }

    private String readFen() throws Exception {
        send("d");
        send("isready");
        String fen = null, line;
        while ((line = out.readLine()) != null) {
            if (line.startsWith("Fen: ")) fen = line.substring(5).trim();
            if (line.equals("readyok")) break;
        }
        if (fen == null) throw new IllegalStateException("Engine did not return a position");
        return fen;
    }

    private static String resolveNotation(String token, List<String> legal, String fen) {
        String san = token.replaceAll("[+#?!]+$", "").replace('0', 'O');
        if (legal.contains(san.toLowerCase(java.util.Locale.ROOT))) return san.toLowerCase(java.util.Locale.ROOT);
        String[] parts = fen.split(" ");
        boolean white = "w".equals(parts[1]);
        if ("O-O".equals(san) || "O-O-O".equals(san)) {
            String castle = (white ? "e1" : "e8") + ("O-O".equals(san) ? "g" : "c") + (white ? "1" : "8");
            if (legal.contains(castle)) return castle;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "^([KQRBN])?([a-h])?([1-8])?(x)?([a-h][1-8])(?:=?([QRBN]))?$").matcher(san);
        if (!m.matches()) throw new IllegalArgumentException("Invalid move: " + token);
        char piece = m.group(1) == null ? 'P' : m.group(1).charAt(0);
        char[][] board = new char[8][8];
        String[] rows = parts[0].split("/");
        for (int r = 0; r < 8; r++) {
            int f = 0;
            for (char p : rows[r].toCharArray()) {
                if (p >= '1' && p <= '8') for (int i=0;i<p-'0';i++) board[r][f++]='.';
                else board[r][f++]=p;
            }
        }
        List<String> matches = new ArrayList<>();
        for (String u : legal) {
            if (!u.substring(2,4).equals(m.group(5))) continue;
            if (Character.toUpperCase(board[8-(u.charAt(1)-'0')][u.charAt(0)-'a']) != piece) continue;
            if (m.group(2)!=null && u.charAt(0)!=m.group(2).charAt(0)) continue;
            if (m.group(3)!=null && u.charAt(1)!=m.group(3).charAt(0)) continue;
            boolean capture = board[8-(u.charAt(3)-'0')][u.charAt(2)-'a'] != '.' ||
                    (piece=='P' && u.charAt(0)!=u.charAt(2));
            if (capture != (m.group(4)!=null)) continue;
            if (m.group(6)==null ? u.length()!=4 : u.length()!=5 ||
                    Character.toUpperCase(u.charAt(4))!=m.group(6).charAt(0)) continue;
            matches.add(u);
        }
        if (matches.size()!=1) throw new IllegalArgumentException("Illegal or ambiguous move: " + token);
        return matches.get(0);
    }

    private int parseSafe(String s, int dflt) {
        try { return Integer.parseInt(s); } catch (Exception e) { return dflt; }
    }

    public synchronized void stop() {
        ready = false;
        try { if (in != null) { send("stop"); send("quit"); in.close(); } } catch (Exception ignored) {}
        try { if (out != null) out.close(); } catch (Exception ignored) {}
        if (proc != null) proc.destroy();
        proc = null;
    }

    private void send(String cmd) throws Exception {
        in.write(cmd);
        in.write("\n");
        in.flush();
    }

    private void waitFor(String token, long timeoutMs) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutMs;
        String line;
        while (System.currentTimeMillis() < deadline && (line = out.readLine()) != null) {
            if (line.contains(token)) return;
        }
        throw new RuntimeException("Timed out waiting for: " + token);
    }
}
