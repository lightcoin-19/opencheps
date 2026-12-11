package com.opencheps.overlay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import com.opencheps.util.Prefs;
import android.widget.TextView;

import com.opencheps.R;
import com.opencheps.util.Side;

public class FloatingPanel {

    private final Context ctx;
    private final WindowManager wm;
    private View root;
    private WindowManager.LayoutParams lp;
    private TextView statusTv, evalTv, sideWhiteTv, sideBlackTv;
    private ImageButton toggleBtn;
    private boolean paused = false;
    private Side userSide = Side.WHITE;
    private int screenW, screenH;

    public interface Listener {
        void onPauseToggle(boolean paused);
        void onStop();
        void onRecalibrate();
        void onSideChange(Side newSide);
    }
    private Listener listener;

    public FloatingPanel(Context ctx) {
        this.ctx = ctx;
        this.wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
    }

    public void setListener(Listener l) { this.listener = l; }

    @SuppressLint("ClickableViewAccessibility")
    public void attach() {
        if (root != null) return;
        root = LayoutInflater.from(ctx).inflate(R.layout.floating_panel, null);
        statusTv    = root.findViewById(R.id.panelStatus);
        evalTv      = root.findViewById(R.id.panelEval);
        sideWhiteTv = root.findViewById(R.id.sideWhite);
        sideBlackTv = root.findViewById(R.id.sideBlack);
        toggleBtn   = root.findViewById(R.id.panelToggle);
        ImageButton stopBtn  = root.findViewById(R.id.panelStop);
        ImageButton recalBtn = root.findViewById(R.id.panelRecal);

        toggleBtn.setOnClickListener(v -> {
            paused = !paused;
            toggleBtn.setImageResource(paused
                    ? android.R.drawable.ic_media_play
                    : android.R.drawable.ic_media_pause);
            if (listener != null) listener.onPauseToggle(paused);
        });
        stopBtn.setOnClickListener(v -> {
            if (listener != null) listener.onStop();
        });
        recalBtn.setOnClickListener(v -> {
            if (listener != null) listener.onRecalibrate();
        });
        sideWhiteTv.setOnClickListener(v -> chooseSide(Side.WHITE));
        sideBlackTv.setOnClickListener(v -> chooseSide(Side.BLACK));
        addAlignmentControls();
        TextView collapse = new TextView(ctx);
        collapse.setText("− / +");
        collapse.setTextSize(14);
        collapse.setTextColor(0xFFCCCCCC);
        collapse.setContentDescription("Minimize or expand training panel");
        collapse.setPadding(8, 8, 8, 8);
        LinearLayout container = (LinearLayout) root;
        container.addView(collapse);
        collapse.setOnClickListener(v -> {
            boolean hide = container.getChildAt(1).getVisibility() == View.VISIBLE;
            for (int i = 1; i < container.getChildCount() - 1; i++)
                container.getChildAt(i).setVisibility(hide ? View.GONE : View.VISIBLE);
            collapse.setText(hide ? "+" : "− / +");
        });

        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.x = 16;
        lp.y = 80;

        root.setOnTouchListener(new View.OnTouchListener() {
            float dx, dy; int sx, sy; boolean dragging;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        dx = e.getRawX(); dy = e.getRawY();
                        sx = lp.x; sy = lp.y;
                        dragging = false;
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        float dist = (float) Math.hypot(e.getRawX() - dx, e.getRawY() - dy);
                        if (dist > 16) {
                            dragging = true;
                            lp.x = sx + (int) (e.getRawX() - dx);
                            lp.y = sy + (int) (e.getRawY() - dy);
                            try { wm.updateViewLayout(root, lp); } catch (Exception ignored) {}
                            return true;
                        }
                        return false;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        return dragging;
                    default:
                        return false;
                }
            }
        });

        try { wm.addView(root, lp); } catch (Exception ignored) {}
        renderSideToggle();
    }

    private void addAlignmentControls() {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        SharedPreferences sp = Prefs.get(ctx);
        TextView label = new TextView(ctx);
        label.setTextColor(0xFFB0BEC5);
        label.setTextSize(10);
        Runnable refresh = () -> label.setText("Align " +
                sp.getInt("overlay_offset_x_dp", 0) + "," +
                sp.getInt("overlay_offset_y_dp", 0));
        row.addView(label);
        String[] glyph = {"←", "↑", "↓", "→", "0"};
        String[] desc = {"Move overlay left", "Move overlay up", "Move overlay down",
                "Move overlay right", "Reset alignment"};
        int[] dx = {-1, 0, 0, 1, 0};
        int[] dy = {0, -1, 1, 0, 0};
        int width = Math.round(36 * ctx.getResources().getDisplayMetrics().density);
        for (int i = 0; i < glyph.length; i++) {
            final int index = i;
            TextView control = new TextView(ctx);
            control.setText(glyph[i]);
            control.setContentDescription(desc[i]);
            control.setTextColor(0xFFFFFFFF);
            control.setTextSize(18);
            control.setGravity(Gravity.CENTER);
            control.setBackgroundResource(R.drawable.panel_btn_alt);
            row.addView(control, new LinearLayout.LayoutParams(width, width));
            control.setOnClickListener(v -> {
                int x = index == 4 ? 0 : Math.max(-100, Math.min(100,
                        sp.getInt("overlay_offset_x_dp", 0) + dx[index]));
                int y = index == 4 ? 0 : Math.max(-100, Math.min(100,
                        sp.getInt("overlay_offset_y_dp", 0) + dy[index]));
                sp.edit().putInt("overlay_offset_x_dp", x)
                        .putInt("overlay_offset_y_dp", y).putBoolean("board_lock", true).apply();
                refresh.run();
            });
        }
        refresh.run();
        ((LinearLayout) root).addView(row);
        LinearLayout sizeRow = new LinearLayout(ctx);
        sizeRow.setOrientation(LinearLayout.HORIZONTAL);
        sizeRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView sizeLabel = new TextView(ctx);
        sizeLabel.setTextColor(0xFFB0BEC5);
        sizeLabel.setTextSize(11);
        sizeRow.addView(sizeLabel);
        TextView smaller = new TextView(ctx), larger = new TextView(ctx);
        TextView fit = new TextView(ctx), lock = new TextView(ctx);
        TextView[] buttons = {smaller, larger, fit, lock};
        for (TextView button : buttons) {
            button.setTextColor(0xFFFFFFFF);
            button.setTextSize(13);
            button.setGravity(Gravity.CENTER);
            button.setBackgroundResource(R.drawable.panel_btn_alt);
            sizeRow.addView(button, new LinearLayout.LayoutParams(width + 8, width));
        }
        smaller.setText("−"); larger.setText("+");
        Runnable update = () -> {
            sizeLabel.setText("Size " + sp.getInt("board_size_dp", 0) + " ");
            fit.setText(sp.getBoolean("board_full_width", false) ? "Fit ✓" : "Fit");
            lock.setText(sp.getBoolean("board_lock", false) ? "Lock ✓" : "Lock");
        };
        smaller.setOnClickListener(v -> {
            sp.edit().putInt("board_size_dp", Math.max(-100, sp.getInt("board_size_dp", 0)-2)).putBoolean("board_lock", true).apply();
            update.run();
        });
        larger.setOnClickListener(v -> {
            sp.edit().putInt("board_size_dp", Math.min(100, sp.getInt("board_size_dp", 0)+2)).putBoolean("board_lock", true).apply();
            update.run();
        });
        fit.setOnClickListener(v -> {
            sp.edit().putBoolean("board_full_width", !sp.getBoolean("board_full_width", false))
                    .putInt("board_size_dp", 0).putBoolean("board_lock", true).apply();
            update.run();
        });
        lock.setOnClickListener(v -> {
            sp.edit().putBoolean("board_lock", !sp.getBoolean("board_lock", false)).apply();
            update.run();
        });
        update.run();
        ((LinearLayout) root).addView(sizeRow);
    }

    private void chooseSide(Side s) {
        if (s == userSide) return;
        userSide = s;
        renderSideToggle();
        if (listener != null) listener.onSideChange(s);
    }

    private void renderSideToggle() {
        if (sideWhiteTv == null || sideBlackTv == null) return;
        sideWhiteTv.post(() -> {
            if (userSide == Side.WHITE) {
                sideWhiteTv.setBackgroundResource(R.drawable.pill_white);
                sideWhiteTv.setTextColor(0xFF000000);
                sideBlackTv.setBackgroundResource(R.drawable.pill_unselected);
                sideBlackTv.setTextColor(0xFFCCCCCC);
            } else {
                sideBlackTv.setBackgroundResource(R.drawable.pill_black);
                sideBlackTv.setTextColor(0xFFFFFFFF);
                sideWhiteTv.setBackgroundResource(R.drawable.pill_unselected);
                sideWhiteTv.setTextColor(0xFFCCCCCC);
            }
        });
    }

    public void setUserSide(Side s) {
        userSide = s;
        renderSideToggle();
    }

    public void placeBottomLeft(int screenWidth, int screenHeight) {
        this.screenW = screenWidth;
        this.screenH = screenHeight;
        if (root == null || lp == null) return;
        root.post(() -> {
            int h = root.getHeight();
            if (h <= 0) h = 180;
            lp.x = 16;
            lp.y = Math.max(40, screenHeight - h - 200);
            try { wm.updateViewLayout(root, lp); } catch (Exception ignored) {}
        });
    }

    public boolean isPaused() { return paused; }

    public void setStatus(String s) {
        if (statusTv != null) statusTv.post(() -> statusTv.setText(s));
    }

    public void setEval(String s) {
        if (evalTv != null) evalTv.post(() -> evalTv.setText(s == null ? "" : s));
    }

    public void detach() {
        if (root != null) {
            try { wm.removeView(root); } catch (Exception ignored) {}
            root = null;
        }
    }
}
