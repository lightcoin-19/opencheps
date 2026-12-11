package com.opencheps.vision;

import android.graphics.Bitmap;
import android.util.Log;

public class BoardDetector {

    public static class Board {
        public final int left, top, side;
        public final float square;
        public final double confidence;
        public Board(int left, int top, int side, double confidence) {
            this.left = left; this.top = top; this.side = side;
            this.square = side / 8f;
            this.confidence = confidence;
        }
    }

    private static final String TAG = "OC/Detector";
    private static final int WORK_MAX_EDGE = 480;
    private static final double ACCEPT_THRESHOLD = 18.0;

    public static Board locate(Bitmap src) {
        if (src == null) return null;
        long t0 = System.nanoTime();

        int W0 = src.getWidth(), H0 = src.getHeight();
        float scale = Math.min(1f, (float) WORK_MAX_EDGE / Math.max(W0, H0));
        int W = Math.max(64, Math.round(W0 * scale));
        int H = Math.max(64, Math.round(H0 * scale));

        Bitmap work = (scale < 0.999f)
                ? Bitmap.createScaledBitmap(src, W, H, true)
                : src;

        int[] argb = new int[W * H];
        work.getPixels(argb, 0, W, 0, 0, W, H);
        if (work != src) work.recycle();

        int[] gray = new int[W * H];
        for (int i = 0; i < gray.length; i++) {
            int p = argb[i];
            int r = (p >> 16) & 0xFF, g = (p >> 8) & 0xFF, b = p & 0xFF;
            gray[i] = (r * 299 + g * 587 + b * 114) / 1000;
        }

        int Wp = W + 1;
        long[] ii = new long[Wp * (H + 1)];
        for (int y = 0; y < H; y++) {
            long row = 0;
            int srcBase = y * W;
            int dstBase = (y + 1) * Wp;
            int prevBase = y * Wp;
            for (int x = 0; x < W; x++) {
                row += gray[srcBase + x];
                ii[dstBase + x + 1] = ii[prevBase + x + 1] + row;
            }
        }

        int minSide = Math.max(80, Math.min(W, H) / 3);
        int maxSide = Math.min(W, H);

        if (minSide > maxSide) return null;
        Candidate best = null;

        int sizeStep = Math.max(4, (maxSide - minSide) / 24);
        for (int s = minSide; ; s = Math.min(maxSide, s + sizeStep)) {
            int posStep = Math.max(3, s / 16);
            for (int y = 0; ; y = Math.min(H - s, y + posStep)) {
                for (int x = 0; ; x = Math.min(W - s, x + posStep)) {
                    double score = checkerScore(ii, Wp, x, y, s);
                    if (best == null || score > best.score) {
                        best = new Candidate(x, y, s, score);
                    }
                    if (x == W - s) break;
                }
                if (y == H - s) break;
            }
            if (s == maxSide) break;
        }

        if (best == null) return null;

        Candidate refined = refine(ii, Wp, W, H, best, sizeStep);

        long elapsed = (System.nanoTime() - t0) / 1_000_000;
        Log.d(TAG, "locate: " + W + "x" + H + " best=" + refined.score
                + " bbox=(" + refined.x + "," + refined.y + ",s=" + refined.side + ")"
                + " in " + elapsed + " ms");

        if (refined.score < ACCEPT_THRESHOLD) return null;

        int left = Math.round(refined.x / scale);
        int top  = Math.round(refined.y / scale);
        int side = Math.round(refined.side / scale);
        return new Board(left, top, side, refined.score);
    }

    private static Candidate refine(long[] ii, int Wp, int W, int H, Candidate c, int sizeStep) {
        Candidate best = c;
        int radius = Math.max(3, c.side / 16);
        int maxSide = Math.min(W, H);
        // Refine actual board width, including widths not divisible by eight.
        for (int s = Math.max(40, c.side - sizeStep); s <= Math.min(maxSide, c.side + sizeStep); s++) {
            int cx = c.x + (c.side - s) / 2;
            int cy = c.y + (c.side - s) / 2;
            for (int y = Math.max(0, cy - radius); y <= Math.min(H - s, cy + radius); y++) {
                for (int x = Math.max(0, cx - radius); x <= Math.min(W - s, cx + radius); x++) {
                    double sc = checkerScore(ii, Wp, x, y, s);
                    if (sc > best.score) best = new Candidate(x, y, s, sc);
                }
            }
        }
        return best;
    }

    private static double checkerScore(long[] ii, int Wp, int x0, int y0, int side) {
        float cell = side / 8f;
        int samp = Math.max(2, (int) (cell / 5));
        int inset = Math.max(1, (int) (cell / 6));
        double light = 0, dark = 0, light2 = 0, dark2 = 0;
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                int cx = x0 + Math.round(f * cell);
                int cy = y0 + Math.round(r * cell);
                int right = x0 + Math.round((f + 1) * cell);
                int bottom = y0 + Math.round((r + 1) * cell);
                double a = boxMean(ii,Wp,cx+inset,cy+inset,samp);
                double b = boxMean(ii,Wp,right-inset-samp,cy+inset,samp);
                double c = boxMean(ii,Wp,cx+inset,bottom-inset-samp,samp);
                double d = boxMean(ii,Wp,right-inset-samp,bottom-inset-samp,samp);
                double min = Math.min(Math.min(a,b),Math.min(c,d));
                double max = Math.max(Math.max(a,b),Math.max(c,d));
                double median = (a+b+c+d-min-max)*0.5;
                if (((r+f)&1)==0) {light+=median;light2+=median*median;}
                else {dark+=median;dark2+=median*median;}
            }
        }
        double meanL=light/32,meanD=dark/32;
        double sigmaL=Math.sqrt(Math.max(0,light2/32-meanL*meanL));
        double sigmaD=Math.sqrt(Math.max(0,dark2/32-meanD*meanD));
        double sep=meanL-meanD;
        return sep*sep/(4.0+sigmaL+sigmaD);
    }

    private static double boxMean(long[] ii, int Wp, int x, int y, int s) {
        int x2 = x + s, y2 = y + s;
        long sum = ii[y2 * Wp + x2] - ii[y * Wp + x2] - ii[y2 * Wp + x] + ii[y * Wp + x];
        return (double) sum / (s * s);
    }

    private static final class Candidate {
        final int x, y, side;
        final double score;
        Candidate(int x, int y, int side, double score) {
            this.x = x; this.y = y; this.side = side; this.score = score;
        }
    }
}
