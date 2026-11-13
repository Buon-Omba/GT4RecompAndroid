package com.gt4recomp.android;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Il menu di debug (pulsante DEBUG accanto a START), disegnato a mano in stile Material You (Material 3): colori dinamici del
 * sistema (Android 12+, presi dallo sfondo del telefono), schema scuro, superficie con angoli da 28dp, righe con l'effetto al tocco,
 * interruttori e un pulsante segmentato. Nessuna libreria: solo le classi di Android.
 *
 * A sinistra le azioni (salva, carica, nascondi i comandi, esci), a destra le impostazioni (FPS, limite, filtro, frame skip,
 * interfaccia verticale). Con il telefono in verticale le due colonne stanno una sotto l'altra.
 */
final class DebugMenu {
    /** Quello che il menu chiede al gioco (GT4Activity). */
    interface Host {
        void quickSave();

        void quickLoad();

        boolean hasSavedState();

        boolean fpsShown();

        void setFpsShown(boolean show);

        int fpsCap();  // 0 = illimitato

        void setFpsCap(int cap);

        int look();

        void setLook(int look);

        boolean frameSkip();

        void setFrameSkip(boolean on);

        boolean portrait();

        void setPortrait(boolean portrait);  // ruota subito; in verticale il giroscopio è spento

        void hideControls();

        void exitGame();
    }

    // i filtri dell'immagine nell'ordine del runtime (window.cpp, keymap.cpp: crisp, crisp_edges, soft, soft_edges, sharp, sharp_edges)
    static final String[] LOOK_WORDS = {"crisp", "crisp_edges", "soft", "soft_edges", "sharp", "sharp_edges"};
    static final String[] LOOK_NAMES = {"Pixel netti", "Pixel netti + bordi smussati", "Morbido, come una TV", "Morbido + bordi smussati", "Nitido",
                                        "Nitido + bordi smussati"};
    static final String[] LOOK_NOTES = {"Il più leggero per la GPU (predefinito)", "Le scalette dei bordi vengono smussate", "Sfuma i pixel fra loro",
                                        "Sfumato, e scalette smussate", "Ingrandimento cubico e più contrasto: il più pesante",
                                        "Nitido, e scalette smussate"};

    private final Activity mActivity;
    private final Host mHost;
    private final float mDp;

    // Material 3, schema scuro, dai colori dinamici del sistema
    private final int mSurface, mOnSurface, mOnSurfaceVariant, mPrimary, mOnPrimary, mSecondaryContainer, mOnSecondaryContainer, mOutline,
        mOutlineVariant, mSurfaceVariant;

    DebugMenu(Activity activity, Host host) {
        mActivity = activity;
        mHost = host;
        mDp = activity.getResources().getDisplayMetrics().density;
        mSurface = color(android.R.color.system_neutral1_900, 0xFF1B1B1F);
        mOnSurface = color(android.R.color.system_neutral1_100, 0xFFE4E1E6);
        mOnSurfaceVariant = color(android.R.color.system_neutral2_200, 0xFFC7C5D0);
        mPrimary = color(android.R.color.system_accent1_200, 0xFFB7C4FF);
        mOnPrimary = color(android.R.color.system_accent1_800, 0xFF1E2C60);
        mSecondaryContainer = color(android.R.color.system_accent2_700, 0xFF404659);
        mOnSecondaryContainer = color(android.R.color.system_accent2_100, 0xFFDCE1F9);
        mOutline = color(android.R.color.system_neutral2_400, 0xFF90909A);
        mOutlineVariant = color(android.R.color.system_neutral2_700, 0xFF46464F);
        mSurfaceVariant = color(android.R.color.system_neutral2_800, 0xFF2F3036);
    }

    private int color(int id, int fallback) {
        try {
            return mActivity.getColor(id);
        } catch (Exception e) {
            return fallback;
        }
    }

    private int dp(float v) {
        return Math.round(v * mDp);
    }

    // ------------------------------------------------------------------------------------------------ il menu

    void show() {
        Dialog dialog = newDialog();

        LinearLayout card = surface();
        card.addView(title("Debug"));

        LinearLayout columns = new LinearLayout(mActivity);
        columns.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout left = new LinearLayout(mActivity);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(row("Salva Stato", null, null, v -> {
            dialog.dismiss();
            mHost.quickSave();
        }));
        left.addView(row("Carica Stato", mHost.hasSavedState() ? null : "Nessuno stato salvato", null, v -> {
            dialog.dismiss();
            mHost.quickLoad();
        }));
        left.addView(row("Nascondi i comandi", "Tasto Indietro per farli ricomparire", null, v -> {
            dialog.dismiss();
            mHost.hideControls();
        }));
        left.addView(row("Esci dal gioco", null, null, v -> {
            dialog.dismiss();
            mHost.exitGame();
        }));

        LinearLayout right = new LinearLayout(mActivity);
        right.setOrientation(LinearLayout.VERTICAL);
        M3Switch fps = toggle(mHost.fpsShown());
        right.addView(row("Mostra FPS", null, fps, v -> fps.toggle()));
        fps.setListener(mHost::setFpsShown);
        right.addView(capRow());
        TextView[] lookNote = new TextView[1];
        View look = row("Filtro immagine", LOOK_NAMES[mHost.look()], null, null);
        lookNote[0] = look.findViewWithTag("supporting");
        look.setOnClickListener(v -> showLooks(lookNote[0]));
        right.addView(look);
        M3Switch skip = toggle(mHost.frameSkip());
        right.addView(row("Frame Skip (al riavvio dell'app)", null, skip, v -> skip.toggle()));
        skip.setListener(mHost::setFrameSkip);
        M3Switch vertical = toggle(mHost.portrait());
        right.addView(row("Interfaccia verticale", "Il giroscopio si spegne", vertical, v -> vertical.toggle()));
        vertical.setListener(on -> {
            dialog.dismiss();  // la finestra va rifatta per la nuova forma dello schermo
            mHost.setPortrait(on);
        });

        android.util.DisplayMetrics m = mActivity.getResources().getDisplayMetrics();
        boolean tall = m.heightPixels > m.widthPixels;
        View gap = new View(mActivity);
        gap.setBackgroundColor(mOutlineVariant);
        if (tall) {  // in verticale: azioni sopra, impostazioni sotto
            columns.setOrientation(LinearLayout.VERTICAL);
            columns.addView(left, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams gapLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
            gapLp.setMargins(dp(16), dp(8), dp(16), dp(8));
            columns.addView(gap, gapLp);
            columns.addView(right, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            columns.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams gapLp = new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT);
            gapLp.setMargins(dp(8), dp(4), dp(8), dp(4));
            columns.addView(gap, gapLp);
            columns.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f));
        }
        card.addView(columns);

        card.addView(actions(textButton("Chiudi", v -> dialog.dismiss())));
        showIn(dialog, card, 720);
    }

    /** Limite FPS: pulsante segmentato 25 / 50 / Illimitato (GT4 PAL va a 50 Hz: 25 è un'immagine sì e una no). */
    private View capRow() {
        LinearLayout box = new LinearLayout(mActivity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(10), dp(16), dp(10));
        box.addView(label("Limite FPS", 16, mOnSurface, false));

        final int[] caps = {25, 50, 0};
        final String[] names = {"25", "50", "Illimitato"};
        LinearLayout seg = new LinearLayout(mActivity);
        seg.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] buttons = new TextView[caps.length];
        for (int i = 0; i < caps.length; ++i) {
            TextView b = label(names[i], 14, mOnSurface, true);
            b.setGravity(Gravity.CENTER);
            b.setMinHeight(dp(40));
            final int index = i;
            b.setOnClickListener(v -> {
                mHost.setFpsCap(caps[index]);
                paintSegments(buttons, caps, caps[index]);
            });
            buttons[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), i == 2 ? 1.6f : 1f);
            if (i > 0) lp.leftMargin = -dp(1);  // i bordi dei segmenti si sovrappongono
            seg.addView(b, lp);
        }
        paintSegments(buttons, caps, mHost.fpsCap());
        LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        segLp.topMargin = dp(8);
        box.addView(seg, segLp);
        return box;
    }

    private void paintSegments(TextView[] buttons, int[] caps, int selected) {
        float r = dp(20);
        for (int i = 0; i < buttons.length; ++i) {
            boolean on = caps[i] == selected;
            float[] radii = i == 0 ? new float[] {r, r, 0, 0, 0, 0, r, r} : i == buttons.length - 1 ? new float[] {0, 0, r, r, r, r, 0, 0} : new float[8];
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadii(radii);
            g.setColor(on ? mSecondaryContainer : Color.TRANSPARENT);
            g.setStroke(dp(1), mOutline);
            buttons[i].setBackground(new RippleDrawable(ColorStateList.valueOf(withAlpha(mOnSurface, 0x1F)), g, null));
            buttons[i].setTextColor(on ? mOnSecondaryContainer : mOnSurface);
            buttons[i].setText((on ? "✓ " : "") + buttons[i].getText().toString().replace("✓ ", ""));
        }
    }

    /** La scelta del filtro: un elenco con il pallino (radio) e una riga di spiegazione per ognuno. */
    private void showLooks(TextView note) {
        Dialog dialog = newDialog();
        LinearLayout card = surface();
        card.addView(title("Filtro immagine"));
        TextView intro = label("Come l'immagine del gioco viene ingrandita fino allo schermo. Si applica subito.", 14, mOnSurfaceVariant, false);
        intro.setPadding(dp(16), 0, dp(16), dp(8));
        card.addView(intro);
        int current = mHost.look();
        LinearLayout list = new LinearLayout(mActivity);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < LOOK_NAMES.length; ++i) {
            final int index = i;
            View radio = radio(i == current);
            list.addView(row(LOOK_NAMES[i], LOOK_NOTES[i], radio, v -> {
                mHost.setLook(index);
                note.setText(LOOK_NAMES[index]);
                dialog.dismiss();
            }));
        }
        card.addView(list);  // la finestra intera scorre (showIn), se è più alta dello schermo
        card.addView(actions(textButton("Annulla", v -> dialog.dismiss())));
        showIn(dialog, card, 460);
    }

    // ------------------------------------------------------------------------------------------------ pezzi in stile Material 3

    private Dialog newDialog() {
        Dialog d = new Dialog(mActivity);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return d;
    }

    private void showIn(Dialog dialog, LinearLayout card, int maxWidthDp) {
        ScrollView scroll = new ScrollView(mActivity);
        scroll.addView(card);
        dialog.setContentView(scroll);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setDimAmount(0.5f);
            int screen = mActivity.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(dp(maxWidthDp), screen - dp(48)), ViewGroup.LayoutParams.WRAP_CONTENT);
            // in orizzontale il telefono è basso: la finestra resta dentro lo schermo con un margine, e il contenuto scorre
            int tall = mActivity.getResources().getDisplayMetrics().heightPixels - dp(32);
            scroll.setLayoutParams(new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.measure(View.MeasureSpec.makeMeasureSpec(Math.min(dp(maxWidthDp), screen - dp(48)), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            if (card.getMeasuredHeight() > tall) w.setLayout(Math.min(dp(maxWidthDp), screen - dp(48)), tall);
            // la finestra del menu non deve far ricomparire le barre di sistema
            w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
        dialog.show();
    }

    private LinearLayout surface() {
        LinearLayout card = new LinearLayout(mActivity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(mSurface);
        bg.setCornerRadius(dp(28));
        card.setBackground(bg);
        card.setPadding(dp(8), dp(20), dp(8), dp(8));
        return card;
    }

    private TextView title(String text) {
        TextView t = label(text, 24, mOnSurface, false);
        t.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        t.setPadding(dp(16), 0, dp(16), dp(12));
        return t;
    }

    private TextView label(String text, int sp, int color, boolean medium) {
        TextView t = new TextView(mActivity);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(medium ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    /** Una riga di elenco: testo, eventuale riga di supporto (tag "supporting"), eventuale controllo a destra; tutta la riga si tocca. */
    private View row(String text, String supporting, View trailing, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(mActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(52));
        row.setPadding(dp(16), dp(6), dp(12), dp(6));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(16));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(withAlpha(mOnSurface, 0x1F)), null, mask));
        row.setClickable(true);
        if (click != null) row.setOnClickListener(click);

        LinearLayout texts = new LinearLayout(mActivity);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(label(text, 16, mOnSurface, false));
        if (supporting != null) {
            TextView s = label(supporting, 13, mOnSurfaceVariant, false);
            s.setTag("supporting");
            texts.addView(s);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (trailing != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(12);
            row.addView(trailing, lp);
        }
        return row;
    }

    private M3Switch toggle(boolean on) {
        M3Switch s = new M3Switch(mActivity, mPrimary, mOnPrimary, mSurfaceVariant, mOutline, mDp);
        s.setChecked(on, false);
        return s;
    }

    /**
     * Interruttore Material 3 disegnato a mano (lo Switch di sistema, con il tema vecchio di SDLActivity, non ha grafica): binario
     * 52x32dp arrotondato, pieno del colore primario quando è acceso e bordato quando è spento; il pallino passa da 16 a 24dp e scorre
     * a destra, con una breve animazione.
     */
    static final class M3Switch extends View {
        interface Listener {
            void changed(boolean on);
        }

        private final int mOn, mOnThumb, mOffTrack, mOffLine;
        private final float mDp;
        private final android.graphics.Paint mPaint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF mTrack = new android.graphics.RectF();
        private boolean mChecked;
        private float mPos;  // 0 spento, 1 acceso (animato)
        private Listener mListener;

        M3Switch(android.content.Context c, int on, int onThumb, int offTrack, int offLine, float dp) {
            super(c);
            mOn = on;
            mOnThumb = onThumb;
            mOffTrack = offTrack;
            mOffLine = offLine;
            mDp = dp;
            setClickable(true);
            setOnClickListener(v -> toggle());
        }

        void setListener(Listener l) {
            mListener = l;
        }

        void toggle() {
            setChecked(!mChecked, true);
            if (mListener != null) mListener.changed(mChecked);
        }

        void setChecked(boolean on, boolean animate) {
            mChecked = on;
            if (!animate) {
                mPos = on ? 1f : 0f;
                invalidate();
                return;
            }
            android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(mPos, on ? 1f : 0f);
            a.setDuration(150);
            a.addUpdateListener(an -> {
                mPos = (float) an.getAnimatedValue();
                invalidate();
            });
            a.start();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(Math.round(52 * mDp), Math.round(32 * mDp));
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            float w = getWidth(), h = getHeight(), line = 2 * mDp;
            mTrack.set(line / 2, line / 2, w - line / 2, h - line / 2);
            mPaint.setStyle(android.graphics.Paint.Style.FILL);
            mPaint.setColor(blend(mOffTrack, mOn, mPos));
            canvas.drawRoundRect(mTrack, h / 2, h / 2, mPaint);
            if (mPos < 1f) {
                mPaint.setStyle(android.graphics.Paint.Style.STROKE);
                mPaint.setStrokeWidth(line);
                mPaint.setColor(blend(mOffLine, mOn, mPos));
                canvas.drawRoundRect(mTrack, h / 2, h / 2, mPaint);
            }
            float r = (8 + 4 * mPos) * mDp;  // raggio del pallino: 8dp spento, 12dp acceso
            float cx = h / 2 + (w - h) * mPos;
            mPaint.setStyle(android.graphics.Paint.Style.FILL);
            mPaint.setColor(blend(mOffLine, mOnThumb, mPos));
            canvas.drawCircle(cx, h / 2, r, mPaint);
        }

        private static int blend(int a, int b, float t) {
            int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
            return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
        }
    }

    /** Pallino di scelta (radio) disegnato: anello, e il punto pieno quando è scelto. */
    private View radio(boolean on) {
        FrameLayout f = new FrameLayout(mActivity);
        int size = dp(20);
        GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setStroke(dp(2), on ? mPrimary : mOnSurfaceVariant);
        f.setBackground(ring);
        if (on) {
            View dot = new View(mActivity);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(mPrimary);
            dot.setBackground(d);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(10), dp(10), Gravity.CENTER);
            f.addView(dot, lp);
        }
        f.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        f.setMinimumWidth(size);
        f.setMinimumHeight(size);
        return f;
    }

    private TextView textButton(String text, View.OnClickListener click) {
        TextView b = label(text, 14, mPrimary, true);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(16), 0, dp(16), 0);
        b.setMinHeight(dp(40));
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(20));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(withAlpha(mPrimary, 0x1F)), null, mask));
        b.setOnClickListener(click);
        return b;
    }

    private View actions(View button) {
        LinearLayout bar = new LinearLayout(mActivity);
        bar.setGravity(Gravity.END);
        bar.setPadding(dp(8), dp(8), dp(8), dp(4));
        bar.addView(button, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));
        return bar;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
