package dev.biliquiet.module;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colors and small native controls shared by the settings pages. */
final class Appearance {
    static final String NIGHT = "night", PURE = "pureBlack", COLOR = "palette", DYNAMIC = "dynamic";
    static final String[] LABELS = {"青绿", "海蓝", "靛紫", "玫红", "橙红", "石墨"};
    static final int[] LIGHT = {
        0xff007961, 0xff1765ce, 0xff6950bd, 0xffb9356c, 0xffb04d19, 0xff475669
    };
    static final int[] DARK = {
        0xff72e2be, 0xffa0c6ff, 0xffc8b4ff, 0xffffa7c6, 0xffffaf80, 0xffb9c9de
    };
    final Context context;
    final boolean dark, pure, dynamic;
    final int accent, bg, card, title, sub, faint, track, line, tint, palette, mode, brand;
    final float scale;

    Appearance(Context c, SharedPreferences prefs) {
        context = c;
        scale = c.getResources().getDisplayMetrics().density;
        mode = prefs.getInt(NIGHT, 0);
        int system = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == 2 || (mode == 0 && system == Configuration.UI_MODE_NIGHT_YES);
        pure = prefs.getBoolean(PURE, false);
        palette = prefs.getInt(COLOR, 0);
        dynamic = Build.VERSION.SDK_INT >= 31 && prefs.getBoolean(DYNAMIC, false);
        int day = LIGHT[palette], night = DARK[palette];
        if (dynamic) {
            day = c.getColor(android.R.color.system_accent1_600);
            night = c.getColor(android.R.color.system_accent1_200);
        }
        accent = dark ? night : day;
        brand = blend(day, 0xff0b1822, dark ? .47f : .18f);
        bg = dark ? (pure ? Color.BLACK : 0xff111315) : 0xfff5f6f8;
        card = dark ? (pure ? 0xff131416 : 0xff1e2023) : Color.WHITE;
        title = dark ? 0xfff3f4f6 : 0xff1a1c20;
        sub = dark ? 0xffb4b8c0 : 0xff646871;
        faint = dark ? 0xffa3a7ae : 0xff71757e;
        line = dark ? 0xff323438 : 0xffeeeff2;
        track = dark ? 0xff51545a : 0xffd9dbe1;
        tint = blend(card, accent, dark ? .15f : .095f);
    }

    static int blend(int a, int b, float t) {
        return Color.rgb(
                (int) (Color.red(a) * (1 - t) + Color.red(b) * t),
                (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
                (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    int dp(float n) {
        return Math.round(n * scale);
    }

    void pad(View v, int l, int t, int r, int b) {
        v.setPadding(dp(l), dp(t), dp(r), dp(b));
    }

    GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    void click(View v, int radius, View.OnClickListener action) {
        v.setForeground(
                new RippleDrawable(
                        android.content.res.ColorStateList.valueOf(
                                (accent & 0xffffff) | 0x24000000),
                        null,
                        round(Color.WHITE, radius)));
        v.setFocusable(true);
        v.setOnClickListener(action);
    }

    TextView text(String value, float size, int color, boolean bold) {
        TextView t = new TextView(context);
        t.setText(value);
        t.setTextColor(color);
        t.setTextSize(size);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setGravity(Gravity.CENTER_VERTICAL);
        return t;
    }

    LinearLayout col() {
        LinearLayout l = new LinearLayout(context);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout row() {
        LinearLayout l = new LinearLayout(context);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    LinearLayout box() {
        LinearLayout group = col();
        group.setBackground(round(card, 20));
        group.setClipToOutline(true);
        return group;
    }

    LinearLayout.LayoutParams flex() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
    }

    void divider(LinearLayout v) {
        View bar = new View(context);
        bar.setBackgroundColor(line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        lp.setMargins(dp(18), 0, dp(18), 0);
        v.addView(bar, lp);
    }

    enum Symbol {
        BACK,
        NEXT,
        PALETTE,
        TICK,
        OPEN,
        CLEAR,
        UPDATE,
        RELOAD,
        SUN,
        MOON,
        AUTO
    }

    View icon(Symbol kind, int color) {
        return new View(context) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                c.translate(getWidth() / 2f, getHeight() / 2f);
                c.scale(scale, scale);
                paint.setColor(color);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.85f);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                Path p = new Path();
                switch (kind) {
                    case BACK:
                        p.moveTo(0, -7);
                        p.lineTo(-7, 0);
                        p.lineTo(0, 7);
                        p.moveTo(-7, 0);
                        p.lineTo(9, 0);
                        break;
                    case NEXT:
                        p.moveTo(-2, -4.5f);
                        p.lineTo(2.5f, 0);
                        p.lineTo(-2, 4.5f);
                        break;
                    case OPEN:
                        p.moveTo(-6, 6);
                        p.lineTo(6, -6);
                        p.moveTo(-4, -6);
                        p.lineTo(6, -6);
                        p.lineTo(6, 4);
                        break;
                    case TICK:
                        p.moveTo(-5, 0);
                        p.lineTo(-1.4f, 3.7f);
                        p.lineTo(5.5f, -4);
                        break;
                    case PALETTE:
                        p.moveTo(9, 0);
                        p.cubicTo(9, -12, -9, -12, -9, 0);
                        p.cubicTo(-9, 6, -4, 9, 0, 9);
                        p.cubicTo(4, 9, -1, 4, 3, 4);
                        p.cubicTo(6, 4, 9, 4, 9, 0);
                        paint.setStrokeWidth(2.9f);
                        c.drawPoints(
                                new float[] {-4.7f, 1, -3.4f, -3.3f, .9f, -4.6f, 4.7f, -1.6f},
                                paint);
                        paint.setStrokeWidth(1.7f);
                        break;
                    case CLEAR:
                        p.moveTo(-7, -5);
                        p.lineTo(7, -5);
                        p.moveTo(-2, -8);
                        p.lineTo(2, -8);
                        p.moveTo(-5, -5);
                        p.lineTo(-4, 7);
                        p.lineTo(4, 7);
                        p.lineTo(5, -5);
                        p.moveTo(-1.6f, -1);
                        p.lineTo(-1.6f, 3);
                        p.moveTo(1.6f, -1);
                        p.lineTo(1.6f, 3);
                        break;
                    case UPDATE:
                        p.moveTo(0, -9);
                        p.lineTo(0, 3);
                        p.moveTo(-5, -2);
                        p.lineTo(0, 3);
                        p.lineTo(5, -2);
                        p.moveTo(-8, 4);
                        p.lineTo(-8, 8);
                        p.lineTo(8, 8);
                        p.lineTo(8, 4);
                        break;
                    case RELOAD:
                        p.addArc(-7, -7, 7, 7, -43, 308);
                        p.moveTo(5, -9);
                        p.lineTo(5, -4);
                        p.lineTo(0, -4);
                        break;
                    case AUTO:
                        c.drawCircle(0, 0, 8, paint);
                        paint.setStyle(Paint.Style.FILL);
                        c.drawArc(-8, -8, 8, 8, 90, 180, true, paint);
                        break;
                    case SUN:
                        c.drawCircle(0, 0, 4.4f, paint);
                        for (int i = 0; i < 8; i++) {
                            c.drawLine(0, -7.5f, 0, -9.5f, paint);
                            c.rotate(45);
                        }
                        break;
                    case MOON:
                        p.moveTo(-1, -8);
                        p.cubicTo(-11, -6, -10, 8, 0, 8);
                        p.quadTo(6, 8, 8, 2);
                        p.cubicTo(3, 4, -3, 0, -1, -8);
                        break;
                }
                c.drawPath(p, paint);
            }
        };
    }

    /** Draw the decoration only within the rounded header. */
    View headerArt() {
        return new View(context) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path path = new Path();

            @Override
            protected void onDraw(Canvas c) {
                c.translate(getWidth(), getHeight());
                c.scale(scale, scale);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(.85f);
                for (int i = 0; i < 24; i++) {
                    paint.setColor(Color.argb(10 + i * 2, 255, 255, 255));
                    path.rewind();
                    path.moveTo(-207 + i * 4, 24);
                    path.cubicTo(-65 + i, -60 - i * 5, -107 + i * 2, 30 - i * 3, 12, -125 + i * 2);
                    c.drawPath(path, paint);
                }
                c.translate(-64, -getHeight() / (2 * scale));
                c.rotate(-10);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0x1effffff);
                c.drawRoundRect(-31, -22, 31, 22, 12, 12, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.5f);
                paint.setColor(0xaaffffff);
                c.drawRoundRect(-31, -22, 31, 22, 12, 12, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(0xe6ffffff);
                paint.setStrokeJoin(Paint.Join.ROUND);
                path.rewind();
                path.moveTo(-5, -8);
                path.lineTo(9, 0);
                path.lineTo(-5, 8);
                path.close();
                c.drawPath(path, paint);
                c.translate(31, -22);
                path.rewind();
                path.moveTo(0, -13);
                path.quadTo(1, -1, 12, 0);
                path.quadTo(1, 1, 0, 13);
                path.quadTo(-1, 1, -12, 0);
                path.quadTo(-1, -1, 0, -13);
                paint.setStyle(Paint.Style.FILL_AND_STROKE);
                paint.setColor(brand);
                paint.setStrokeWidth(6);
                c.drawPath(path, paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Color.WHITE);
                c.drawPath(path, paint);
            }
        };
    }

    final class Toggle extends CompoundButton {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private android.animation.ValueAnimator anim;
        private float progress;

        Toggle(String label, boolean on, OnCheckedChangeListener action) {
            super(context);
            setButtonDrawable(null);
            setBackground(null);
            setContentDescription(label);
            setChecked(on);
            setOnCheckedChangeListener(action);
            setMinHeight(dp(48));
            setPadding(0, 0, 0, 0);
        }

        @Override
        public CharSequence getAccessibilityClassName() {
            return "android.widget.Switch";
        }

        @Override
        public void setChecked(boolean checked) {
            boolean change = isChecked() != checked;
            super.setChecked(checked);
            float goal = checked ? 1 : 0;
            if (!change || !isLaidOut()) {
                progress = goal;
                invalidate();
                return;
            }
            if (anim != null) anim.cancel();
            anim = android.animation.ValueAnimator.ofFloat(progress, goal);
            anim.setDuration(165);
            anim.addUpdateListener(
                    a -> {
                        progress = (float) a.getAnimatedValue();
                        invalidate();
                    });
            anim.start();
        }

        @Override
        protected void onDraw(Canvas c) {
            c.translate(getWidth() / 2f, getHeight() / 2f);
            c.scale(scale, scale);
            int active = dark ? blend(accent, Color.BLACK, .1f) : accent;
            paint.setColor(blend(track, active, progress));
            c.drawRoundRect(-22, -13, 22, 13, 13, 13, paint);
            float x = -9 + progress * 18;
            paint.setColor(0x16000000);
            c.drawCircle(x, 1, 10.5f, paint);
            paint.setColor(dark ? blend(Color.WHITE, 0xff14181b, progress) : Color.WHITE);
            c.drawCircle(x, 0, 10.4f, paint);
        }
    }
}
