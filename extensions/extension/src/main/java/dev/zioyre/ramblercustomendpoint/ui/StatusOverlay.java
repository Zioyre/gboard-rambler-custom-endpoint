package dev.zioyre.ramblercustomendpoint.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.Toast;

import dev.zioyre.ramblercustomendpoint.bridge.RamblerEnhancementsBridge;

/**
 * Small "Listening / Processing" pill drawn on top of the keyboard while a custom-endpoint
 * dictation runs (Google's Rambler UI never starts, so this is the user's feedback channel).
 * Hosts Rambler Enhancements' Hex waveform when that pack is installed, otherwise draws its own
 * RMS level bars. Falls back to Toasts when the host is not an {@link InputMethodService}.
 */
public final class StatusOverlay {
    public enum Mode { HIDDEN, CONNECTING, LISTENING, PROCESSING, MESSAGE }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private PillView view;
    private final Runnable autoHide = this::hide;

    public StatusOverlay(Context context) {
        this.context = context;
    }

    public void show(Mode mode, String label) {
        main.removeCallbacks(autoHide);
        PillView v = ensureView();
        if (v == null) {
            if ((mode == Mode.MESSAGE || mode == Mode.LISTENING || mode == Mode.PROCESSING)
                    && !TextUtils.isEmpty(label)) {
                toast(label);
            }
            return;
        }
        v.setMode(mode, label);
        v.setVisibility(View.VISIBLE);
        v.bringToFront();
    }

    public void setLevel(int level) {
        PillView v = view;
        if (v != null) {
            v.setLevel(level);
        }
    }

    public void setPreview(String text) {
        PillView v = view;
        if (v != null) {
            v.setPreview(text);
        }
    }

    /** Shows a transient message (errors, "Cancelled") and hides after {@code ms}. */
    public void flash(String message, long ms) {
        show(Mode.MESSAGE, message);
        if (view == null) {
            return;
        }
        main.postDelayed(autoHide, ms);
    }

    public void hide() {
        main.removeCallbacks(autoHide);
        PillView v = view;
        if (v != null) {
            v.setMode(Mode.HIDDEN, null);
            v.setVisibility(View.GONE);
        }
    }

    public void detach() {
        hide();
        PillView v = view;
        view = null;
        if (v != null && v.getParent() instanceof ViewGroup) {
            ((ViewGroup) v.getParent()).removeView(v);
        }
    }

    private void toast(String message) {
        try {
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
            // No window token / looper; nothing else to do.
        }
    }

    private PillView ensureView() {
        if (view != null && view.isAttachedToWindow()) {
            return view;
        }
        ViewGroup host = findHostContainer(context);
        if (host == null) {
            return null;
        }
        PillView v = new PillView(host.getContext());
        int h = dp(host.getContext(), 44);
        int margin = dp(host.getContext(), 8);
        ViewGroup.LayoutParams lp;
        if (host instanceof FrameLayout) {
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, h,
                    Gravity.TOP | Gravity.CENTER_HORIZONTAL);
            flp.setMargins(margin, margin, margin, 0);
            lp = flp;
        } else {
            ViewGroup.MarginLayoutParams mlp = new ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, h);
            mlp.setMargins(margin, margin, margin, 0);
            lp = mlp;
        }
        try {
            host.addView(v, lp);
        } catch (Throwable t) {
            return null;
        }
        view = v;
        return v;
    }

    private static ViewGroup findHostContainer(Context context) {
        InputMethodService ime = unwrapIme(context);
        if (ime == null) {
            return null;
        }
        try {
            Dialog dialog = ime.getWindow();
            Window window = dialog == null ? null : dialog.getWindow();
            View decor = window == null ? null : window.getDecorView();
            if (decor == null) {
                return null;
            }
            // Prefer android.R.id.inputArea (the FrameLayout wrapping the keyboard itself) so the
            // pill floats along the top edge of Gboard instead of behind the phone's status bar.
            View inputArea = decor.findViewById(android.R.id.inputArea);
            if (inputArea instanceof FrameLayout) {
                return (ViewGroup) inputArea;
            }
            return decor instanceof FrameLayout ? (ViewGroup) decor : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static InputMethodService unwrapIme(Context context) {
        Context cursor = context;
        while (cursor != null) {
            if (cursor instanceof InputMethodService) {
                return (InputMethodService) cursor;
            }
            cursor = cursor instanceof ContextWrapper ? ((ContextWrapper) cursor).getBaseContext() : null;
        }
        return null;
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /** Bounds-only drawable whose identity keys Rambler Enhancements' waveform session. */
    static final class WaveHostDrawable extends Drawable {
        @Override
        public void draw(Canvas canvas) {
            // Content drawn by RamblerWaveformRuntime.maybeDraw or PillView fallback.
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    static final class PillView extends View {
        private static final int BARS = 24;
        private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fg = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float[] history = new float[BARS];
        private final WaveHostDrawable waveHost = new WaveHostDrawable();
        private Mode mode = Mode.HIDDEN;
        private String label = "";
        private String preview = "";
        private int level;
        private int historyPos;

        PillView(Context c) {
            super(c);
            boolean dark = (c.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            bg.setColor(dark ? 0xE6202124 : 0xF2FFFFFF);
            fg.setColor(0xFF1A73E8);
            text.setColor(dark ? 0xFFE8EAED : 0xFF202124);
            text.setTextSize(TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_SP, 13, c.getResources().getDisplayMetrics()));
            setElevation(dp(c, 4));
            setClickable(false);
            setFocusable(false);
        }

        void setMode(Mode m, String l) {
            mode = m;
            label = l == null ? "" : l;
            if (m != Mode.LISTENING && m != Mode.PROCESSING) {
                preview = "";
            }
            postInvalidateOnAnimation();
        }

        void setLevel(int l) {
            level = Math.max(0, Math.min(100, l));
            history[historyPos] = level / 100f;
            historyPos = (historyPos + 1) % BARS;
            if (RamblerEnhancementsBridge.hasWaveform()) {
                RamblerEnhancementsBridge.onSpeechLevel(level, waveHost, this);
            }
            postInvalidateOnAnimation();
        }

        void setPreview(String p) {
            preview = p == null ? "" : p;
            postInvalidateOnAnimation();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (mode == Mode.HIDDEN) {
                return;
            }
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            rect.set(0, 0, w, h);
            canvas.drawRoundRect(rect, r, r, bg);

            float pad = r * 0.6f;
            float waveLeft = w * 0.58f;
            float waveRight = w - pad;
            String shown = !TextUtils.isEmpty(preview) ? preview : label;
            float textWidth = Math.max(0, waveLeft - pad * 2);
            CharSequence ellipsized = TextUtils.ellipsize(shown, new android.text.TextPaint(text),
                    textWidth, TextUtils.TruncateAt.START);
            float baseline = h / 2f - (text.descent() + text.ascent()) / 2f;
            canvas.drawText(ellipsized.toString(), pad, baseline, text);

            long now = SystemClock.uptimeMillis();
            if (mode == Mode.LISTENING) {
                waveHost.setBounds((int) waveLeft, (int) (h * 0.15f), (int) waveRight, (int) (h * 0.85f));
                if (!RamblerEnhancementsBridge.maybeDraw(waveHost, canvas)) {
                    drawBars(canvas, waveLeft, waveRight, h);
                }
                postInvalidateOnAnimation();
            } else if (mode == Mode.PROCESSING || mode == Mode.CONNECTING) {
                drawPulse(canvas, waveLeft, waveRight, h, now);
                postInvalidateOnAnimation();
            }
        }

        private void drawBars(Canvas canvas, float left, float right, float h) {
            float slot = (right - left) / BARS;
            float barW = slot * 0.55f;
            float mid = h / 2f;
            for (int i = 0; i < BARS; i++) {
                float v = history[(historyPos + i) % BARS];
                float bh = Math.max(h * 0.08f, v * h * 0.7f);
                float x = left + i * slot + (slot - barW) / 2f;
                rect.set(x, mid - bh / 2f, x + barW, mid + bh / 2f);
                canvas.drawRoundRect(rect, barW / 2f, barW / 2f, fg);
            }
        }

        private void drawPulse(Canvas canvas, float left, float right, float h, long now) {
            float mid = h / 2f;
            int dots = 5;
            float slot = (right - left) / dots;
            for (int i = 0; i < dots; i++) {
                double phase = (now / 180.0) - i * 0.7;
                float s = (float) (0.35 + 0.65 * (0.5 + 0.5 * Math.sin(phase)));
                float radius = h * 0.12f * s;
                canvas.drawCircle(left + slot * (i + 0.5f), mid, radius, fg);
            }
        }
    }
}
