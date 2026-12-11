package com.opencheps.vision;

import android.graphics.Bitmap;
import android.util.Log;

import com.opencheps.util.Side;

public class PieceClassifier {

    private static final String TAG = "OC/Classifier";

    private static final char[] START_WHITE_POV = {
        'r','n','b','q','k','b','n','r',
        'p','p','p','p','p','p','p','p',
        '.','.','.','.','.','.','.','.',
        '.','.','.','.','.','.','.','.',
        '.','.','.','.','.','.','.','.',
        '.','.','.','.','.','.','.','.',
        'P','P','P','P','P','P','P','P',
        'R','N','B','Q','K','B','N','R'
    };

    private SquareSampler.Sample[] templates;
    private SquareSampler.Sample[] previousFrame;
    private char[] previousLabels;
    private char[] labels;
    private float emptyEdgeMax;
    private float occupiedEdgeMin;
    private float pieceColorThreshold;
    private float frameChangeThreshold;
    private float whitePieceLumAvg;
    private float blackPieceLumAvg;
    private boolean trained;
    private final float[] emptyLum = new float[2];
    private final java.util.List<SquareSampler.Sample> learnedSamples = new java.util.ArrayList<>();
    private final java.util.List<Character> learnedLabels = new java.util.ArrayList<>();
    private final java.util.List<Integer> learnedParity = new java.util.ArrayList<>();
    private Side bootstrapSide;

    public boolean isTrained() { return trained; }
    public Side bootstrapSide() { return bootstrapSide; }

    public synchronized boolean tryBootstrap(Bitmap bmp, BoardDetector.Board board) {
        if (board == null) return false;
        SquareSampler.Sample[] samples = sampleAll(bmp, board);
        if (samples == null) return false;

        float maxEmptyEdge = 0;
        int emptyCount = 0;
        for (int r = 2; r <= 5; r++) for (int f = 0; f < 8; f++) {
            float e = samples[r * 8 + f].edgeEnergy;
            if (e > maxEmptyEdge) maxEmptyEdge = e;
            emptyCount++;
        }

        float minOccupiedEdge = Float.MAX_VALUE;
        int occCount = 0;
        for (int r = 0; r < 8; r++) {
            if (r >= 2 && r <= 5) continue;
            for (int f = 0; f < 8; f++) {
                float e = samples[r * 8 + f].edgeEnergy;
                if (e < minOccupiedEdge) minOccupiedEdge = e;
                occCount++;
            }
        }

        if (minOccupiedEdge < maxEmptyEdge * 1.5f) {
            Log.i(TAG, "bootstrap reject: minOccupied=" + minOccupiedEdge
                    + " maxEmpty=" + maxEmptyEdge);
            return false;
        }

        emptyEdgeMax = maxEmptyEdge;
        occupiedEdgeMin = minOccupiedEdge;
        pieceColorThreshold = (maxEmptyEdge + minOccupiedEdge) * 0.5f;

        float topLumSum = 0, botLumSum = 0;
        int topN = 0, botN = 0;
        for (int f = 0; f < 8; f++) {
            for (int r : new int[]{0, 1}) {
                topLumSum += samples[r * 8 + f].meanLum;
                topN++;
            }
            for (int r : new int[]{6, 7}) {
                botLumSum += samples[r * 8 + f].meanLum;
                botN++;
            }
        }
        if (topN == 0 || botN == 0) return false;
        float topAvg = topLumSum / topN;
        float botAvg = botLumSum / botN;
        Side side = botAvg > topAvg ? Side.WHITE : Side.BLACK;

        char[] map = side == Side.WHITE ? START_WHITE_POV : flipLabels(START_WHITE_POV);
        templates = samples;
        labels = map;
        learnedSamples.clear(); learnedLabels.clear(); learnedParity.clear();
        float[] sums = new float[2]; int[] counts = new int[2];
        for (int i = 0; i < 64; i++) {
            int parity = ((i / 8) + (i % 8)) & 1;
            if (map[i] == '.') { sums[parity] += samples[i].meanLum; counts[parity]++; }
            else addTemplate(samples[i], map[i], parity);
        }
        for (int p = 0; p < 2; p++) emptyLum[p] = sums[p] / Math.max(1, counts[p]);
        bootstrapSide = side;

        float whiteSum = 0; int whiteN = 0;
        float blackSum = 0; int blackN = 0;
        for (int i = 0; i < 64; i++) {
            char c = labels[i];
            if (c == '.') continue;
            float lum = samples[i].meanLum;
            if (Character.isUpperCase(c)) { whiteSum += lum; whiteN++; }
            else                          { blackSum += lum; blackN++; }
        }
        whitePieceLumAvg = whiteN > 0 ? whiteSum / whiteN : 0.7f;
        blackPieceLumAvg = blackN > 0 ? blackSum / blackN : 0.3f;

        previousFrame = samples;
        previousLabels = new char[64];
        for (int i = 0; i < 64; i++) previousLabels[i] = labels[i];

        float maxBootstrapNoise = 0;
        for (int i = 0; i < 64; i++) {
            if (labels[i] != '.') continue;
            for (int j = i + 1; j < 64; j++) {
                if (labels[j] != '.') continue;
                if ((((i/8)+(i%8))&1) != (((j/8)+(j%8))&1)) continue;
                float d = relativeDistance(samples[i], samples[j]);
                if (d > maxBootstrapNoise) maxBootstrapNoise = d;
            }
        }
        frameChangeThreshold = Math.max(0.3f, maxBootstrapNoise * 2.0f + 0.1f);

        trained = true;
        Log.i(TAG, "BOOTSTRAPPED side=" + side
                + " emptyMax=" + maxEmptyEdge
                + " occMin=" + minOccupiedEdge
                + " thr=" + pieceColorThreshold
                + " frameChangeThr=" + frameChangeThreshold);
        return true;
    }

    public synchronized char[][] classifyBoard(Bitmap bmp, BoardDetector.Board board) {
        if (!trained) return null;
        SquareSampler.Sample[] samples = sampleAll(bmp, board);
        if (samples == null) return null;

        char[][] grid = new char[8][8];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                int idx = r * 8 + f;
                if (previousFrame != null && previousLabels != null) {
                    float fd = relativeDistance(samples[idx], previousFrame[idx]);
                    boolean occupiedNow = samples[idx].edgeEnergy >= pieceColorThreshold;
                    boolean occupiedBefore = previousLabels[idx] != '.';
                    if (occupiedNow == occupiedBefore && fd < frameChangeThreshold) {
                        grid[r][f] = previousLabels[idx];
                        continue;
                    }
                }
                grid[r][f] = classifyOne(samples[idx], r, f);
            }
        }
        return grid;
    }

    public synchronized void commitConfirmed(char[][] grid, Bitmap bmp, BoardDetector.Board board) {
        if (!trained || grid == null) return;
        SquareSampler.Sample[] samples = sampleAll(bmp, board);
        if (samples == null) return;
        // Learn from confirmed moves only; reject uncertain samples instead of poisoning templates.
        if (previousLabels != null) {
            for (int i = 0; i < 64; i++) {
                char next = grid[i / 8][i % 8];
                if (next != '.' && next != 0 && next != previousLabels[i] &&
                        samples[i].edgeEnergy > pieceColorThreshold * 1.15f)
                    addTemplate(samples[i], next, ((i / 8) + (i % 8)) & 1);
            }
        }
        previousFrame = samples;
        if (previousLabels == null) previousLabels = new char[64];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                previousLabels[r * 8 + f] = grid[r][f] == 0 ? '.' : grid[r][f];
            }
        }
    }

    private SquareSampler.Sample[] sampleAll(Bitmap bmp, BoardDetector.Board board) {
        if (board.square < 8) return null;
        int rad = Math.max(4, (int) (board.square * 0.32f));
        SquareSampler.Sample[] samples = new SquareSampler.Sample[64];
        for (int r = 0; r < 8; r++) {
            for (int f = 0; f < 8; f++) {
                int cx = Math.round(board.left + (f + 0.5f) * board.square);
                int cy = Math.round(board.top  + (r + 0.5f) * board.square);
                samples[r * 8 + f] = SquareSampler.sample(bmp, cx, cy, rad);
            }
        }
        return samples;
    }

    private char[] flipLabels(char[] src) {
        char[] o = new char[64];
        for (int r = 0; r < 8; r++)
            for (int f = 0; f < 8; f++)
                o[r * 8 + f] = src[(7 - r) * 8 + (7 - f)];
        return o;
    }

    private void addTemplate(SquareSampler.Sample sample, char label, int parity) {
        // Keep initial templates and a bounded rolling history of confirmed examples.
        if (learnedSamples.size() >= 128) {
            learnedSamples.remove(32); learnedLabels.remove(32); learnedParity.remove(32);
        }
        learnedSamples.add(sample); learnedLabels.add(label); learnedParity.add(parity);
    }

    private float relativeDistance(SquareSampler.Sample a, SquareSampler.Sample b) {
        float sum = 0;
        for (int i = 0; i < a.feature.length; i++) {
            float d = (a.feature[i] - a.meanLum) - (b.feature[i] - b.meanLum);
            sum += d*d;
        }
        return sum;
    }

    private float shapeDistance(SquareSampler.Sample a, SquareSampler.Sample b, int pa, int pb) {
        // Removing the background luminance makes templates usable on either square colour.
        float sum = 0;
        for (int i = 0; i < a.feature.length; i++) {
            float d = (a.feature[i] - emptyLum[pa]) - (b.feature[i] - emptyLum[pb]);
            sum += d*d;
        }
        return 0.35f * sum / a.feature.length + 0.65f * relativeDistance(a,b) / a.feature.length
                + 0.1f * Math.abs(a.edgeEnergy - b.edgeEnergy);
    }

    private char classifyOne(SquareSampler.Sample s, int r, int f) {
        int parity = (r + f) & 1;
        // Last-move highlights can change the background colour without adding a piece.
        if (s.edgeEnergy < pieceColorThreshold) return '.';
        float best = Float.MAX_VALUE;
        char bestC = '.';
        for (int i = 0; i < learnedSamples.size(); i++) {
            float d = shapeDistance(s, learnedSamples.get(i), parity, learnedParity.get(i));
            if (d < best) { best = d; bestC = learnedLabels.get(i); }
        }
        return bestC;
    }

    public synchronized void reset() {
        templates = null;
        labels = null;
        previousFrame = null;
        previousLabels = null;
        trained = false;
        bootstrapSide = null;
        learnedSamples.clear(); learnedLabels.clear(); learnedParity.clear();
    }
}
