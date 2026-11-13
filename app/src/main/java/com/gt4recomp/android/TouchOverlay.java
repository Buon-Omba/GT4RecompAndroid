package com.gt4recomp.android;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;

/**
 * Comandi sullo schermo e sterzo col giroscopio, sopra la superficie del gioco (telefono in orizzontale).
 *
 * A sinistra l'analogico (levetta sinistra del controller) e sotto FRENO (quadrato); a destra GAS (croce) e sopra, affiancati,
 * triangolo e cerchio, grandi la metà del pedale; in alto L1/L2, R1/R2, SELECT, START e GIRO (sterzo col giroscopio acceso/spento:
 * quando si accende, la posizione del telefono in quel momento diventa il centro). Lo sterzo è la rotazione del telefono tenuto come
 * un volante, attorno all'asse perpendicolare allo schermo, rispetto al centro: zona morta di 2 gradi, sterzata piena a 30. Va sulla
 * levetta sinistra, tranne mentre si tocca l'analogico, che ha la precedenza.
 *
 * Accanto a SELECT c'è SALVA (salvataggio rapido dello stato, come F5 sul PC) e accanto a START c'è DEBUG (il menu di debug di
 * GT4Activity). Dal menu i comandi si possono nascondere tutti, DEBUG compreso: tornano con il tasto Indietro (GT4Activity).
 * In alto a sinistra, se acceso dal menu, l'indicatore degli FPS (immagini mostrate al secondo, dal runtime).
 *
 * In verticale (scelta del menu di debug) l'immagine del gioco sta in cima, sotto la fotocamera, a tutta larghezza: sotto
 * l'immagine i dorsali e la riga SALVA/SELECT/START/DEBUG; in fondo a destra GAS, sopra FRENO, sopra triangolo e cerchio; a
 * sinistra l'analogico. Niente GIRO: in verticale lo sterzo col giroscopio è spento.
 *
 * Lo stato va al codice nativo con nativeSetPad (android_touch.cpp), letto a ogni fotogramma.
 */
public class TouchOverlay extends View implements SensorEventListener {
    // bit del controller PS2 (window.cpp, enum Button)
    static final int SELECT = 1, START = 1 << 3;
    static final int L2 = 1 << 8, R2 = 1 << 9, L1 = 1 << 10, R1 = 1 << 11;
    static final int TRIANGLE = 1 << 12, CIRCLE = 1 << 13, CROSS = 1 << 14, SQUARE = 1 << 15;

    static final float DEAD_ZONE_DEG = 2f, FULL_LOCK_DEG = 30f;
    static final float STICK_DEAD_ZONE = 0.08f;
    static final float BIG_SYMBOL = 0.55f;  // il simbolo dei pedali (□ freno, ✕ gas): questa parte del lato corto del pedale

    private static native void nativeSetPad(int buttons, boolean steerOn, float steer, boolean stickOn, float stickX, float stickY);
    static native float nativeShownFps();
    static native void nativeSetFpsCap(int cap);
    static native void nativeSetLook(int look);

    /** Le azioni dei pulsanti che non sono tasti del controller. */
    interface Actions {
        void quickSave();
        void openDebugMenu();
    }

    private static final class Control {
        final String label;
        final int mask;
        final boolean gyro;
        final Runnable action;  // pulsante che fa qualcosa invece di premere un tasto (null: tasto del controller)
        final RectF box = new RectF();
        boolean down;

        Control(String label, int mask, boolean gyro) {
            this(label, mask, gyro, null);
        }

        Control(String label, int mask, boolean gyro, Runnable action) {
            this.label = label;
            this.mask = mask;
            this.gyro = gyro;
            this.action = action;
        }
    }

    private final ArrayList<Control> mControls = new ArrayList<>();
    private final Control mGyroButton, mDebugButton;
    private boolean mHidden;  // comandi nascosti dal menu di debug (anche DEBUG): tornano con Indietro
    private boolean mShowFps;
    private boolean mPortrait;  // schermo più alto che largo: disposizione verticale, giroscopio spento
    private float mFpsX, mFpsY;
    private float mFps;
    private final Paint mFpsText = new Paint(Paint.ANTI_ALIAS_FLAG), mFpsBack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mFpsBox = new RectF();
    private final Runnable mFpsTick = new Runnable() {
        @Override
        public void run() {
            if (!mShowFps) return;
            try {
                mFps = nativeShownFps();
            } catch (UnsatisfiedLinkError notLoaded) {
                mFps = 0;
            }
            invalidate();
            postDelayed(this, 500);
        }
    };
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG), mLine = new Paint(Paint.ANTI_ALIAS_FLAG), mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SensorManager mSensors;
    private final Sensor mGravity;
    private final boolean mRawAccelerometer;

    private int mButtons;
    private boolean mGyroOn = true, mCalibrate = true, mNativeReady = true;
    private float mCenterX, mCenterY = 1f, mGx, mGy, mSteer;

    // analogico: centro e raggio sullo schermo, il dito che lo muove (-1 nessuno) e la posizione da -1 a 1
    private float mStickCx, mStickCy, mStickR;
    private int mStickPointer = -1;
    private float mStickX, mStickY;

    public TouchOverlay(Context context, Actions actions) {
        super(context);
        mControls.add(new Control("SALVA", 0, false, actions::quickSave));
        mControls.add(new Control("L2", L2, false));
        mControls.add(new Control("L1", L1, false));
        mControls.add(new Control("R1", R1, false));
        mControls.add(new Control("R2", R2, false));
        mControls.add(new Control("SELECT", SELECT, false));
        mGyroButton = new Control("GIRO", 0, true);
        mControls.add(mGyroButton);
        mControls.add(new Control("START", START, false));
        mDebugButton = new Control("DEBUG", 0, false, actions::openDebugMenu);
        mControls.add(mDebugButton);
        mControls.add(new Control("△", TRIANGLE, false));
        mControls.add(new Control("○", CIRCLE, false));
        mControls.add(new Control("□", SQUARE, false));  // freno: solo il simbolo, grande (BIG_SYMBOL)
        mControls.add(new Control("✕", CROSS, false));  // gas

        mFpsText.setColor(0xFFFFFFFF);
        mFpsText.setFakeBoldText(true);
        mFpsBack.setColor(0x99000000);
        mFill.setStyle(Paint.Style.FILL);
        mLine.setStyle(Paint.Style.STROKE);
        mText.setTextAlign(Paint.Align.CENTER);
        mText.setColor(0xD0FFFFFF);
        mText.setFakeBoldText(true);

        mSensors = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        Sensor gravity = mSensors != null ? mSensors.getDefaultSensor(Sensor.TYPE_GRAVITY) : null;
        mRawAccelerometer = gravity == null;
        mGravity = gravity != null ? gravity : (mSensors != null ? mSensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) : null);
        setHapticFeedbackEnabled(true);
    }

    boolean hidden() {
        return mHidden;
    }

    boolean fpsShown() {
        return mShowFps;
    }

    void setFpsShown(boolean show) {
        mShowFps = show;
        removeCallbacks(mFpsTick);
        if (show) post(mFpsTick);
        invalidate();
    }

    void setHidden(boolean hidden) {
        mHidden = hidden;
        mButtons = 0;
        releaseStick();
        for (Control c : mControls) c.down = false;
        send();
        invalidate();
    }

    void start() {
        mCalibrate = true;
        if (mSensors != null && mGravity != null) mSensors.registerListener(this, mGravity, SensorManager.SENSOR_DELAY_GAME);
        send();
    }

    void stop() {
        if (mSensors != null) mSensors.unregisterListener(this);
        mButtons = 0;
        mSteer = 0;
        releaseStick();
        for (Control c : mControls) c.down = false;
        send();
    }

    // ------------------------------------------------------------------------------------------------ disposizione

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        mPortrait = h > w;
        if (mPortrait) {
            layoutPortrait(w, h);
            send();
            return;
        }
        float u = h / 100f;  // un centesimo dell'altezza: i comandi hanno la stessa misura su ogni schermo
        mFpsX = 2 * u;
        mFpsY = 16 * u;
        mText.setTextSize(5f * u);
        mFpsText.setTextSize(4.2f * u);
        mLine.setStrokeWidth(Math.max(2f, 0.5f * u));
        set("L2", 2 * u, 3 * u, 20 * u, 13 * u);
        set("L1", 22 * u, 3 * u, 40 * u, 13 * u);
        set("R1", w - 40 * u, 3 * u, w - 22 * u, 13 * u);
        set("R2", w - 20 * u, 3 * u, w - 2 * u, 13 * u);
        float mid = w / 2f;
        set("SELECT", mid - 31 * u, 3 * u, mid - 13 * u, 12 * u);
        set("GIRO", mid - 9 * u, 3 * u, mid + 9 * u, 12 * u);
        set("START", mid + 13 * u, 3 * u, mid + 31 * u, 12 * u);
        set("SALVA", mid - 53 * u, 3 * u, mid - 35 * u, 12 * u);
        set("DEBUG", mid + 35 * u, 3 * u, mid + 53 * u, 12 * u);
        // pedali
        float pl = 3 * u, pr = 36 * u, pt = 68 * u, pb = 97 * u;  // misura del pedale: 33 x 29
        set("□", pl, pt, pr, pb);
        set("✕", w - pr, pt, w - pl, pb);
        // triangolo e cerchio sopra il GAS, affiancati, ognuno metà larghezza e metà altezza del pedale
        float gl = w - pr, gr = w - pl, half = (gr - gl) / 2f, bh = (pb - pt) / 2f, gap = 2 * u;
        set("△", gl, pt - gap - bh, gl + half - gap / 2f, pt - gap);
        set("○", gl + half + gap / 2f, pt - gap - bh, gr, pt - gap);
        // analogico a sinistra, sopra il FRENO
        mStickR = 15 * u;
        mStickCx = (pl + pr) / 2f;
        mStickCy = 43 * u;
    }

    /**
     * In verticale l'immagine del gioco è una striscia 16:9 in cima allo schermo, subito sotto la fotocamera nel display (GT4Activity
     * riduce la superficie del gioco a questa striscia): qui il suo bordo alto, in pixel. La fotocamera è la "display cutout" di
     * Android; senza, un piccolo margine.
     */
    static int portraitImageTop(View v) {
        float dp = v.getResources().getDisplayMetrics().density;
        int top = 0;
        android.view.WindowInsets insets = v.getRootWindowInsets();
        if (insets != null && insets.getDisplayCutout() != null) top = insets.getDisplayCutout().getSafeInsetTop();
        return top + Math.round(4 * dp);
    }

    /** Altezza della striscia dell'immagine in verticale: tutta la larghezza, 16:9 (il gioco gira in widescreen). */
    static int portraitImageHeight(int width) {
        return Math.round(width * 9f / 16f);
    }

    /**
     * In verticale (u = un centesimo della larghezza): l'immagine in alto; subito sotto i dorsali e la riga SALVA/SELECT/START/DEBUG;
     * in fondo a destra, dal basso, GAS, FRENO, poi triangolo e cerchio; a sinistra l'analogico, con il centro all'altezza dello
     * spazio fra FRENO e GAS.
     */
    private void layoutPortrait(int w, int h) {
        float u = w / 100f, H = h / u;
        float imageTop = portraitImageTop(this) / u, imageBottom = imageTop + portraitImageHeight(w) / u;
        mText.setTextSize(4.4f * u);
        mFpsText.setTextSize(4f * u);
        mLine.setStrokeWidth(Math.max(2f, 0.5f * u));
        mFpsX = 2 * u;
        mFpsY = (imageTop + 2f) * u;  // sopra l'immagine, nel suo angolo in alto a sinistra
        // colonna di destra, dal basso: GAS, FRENO, triangolo e cerchio (misure qui sotto); le due righe dei dorsali e dei pulsanti
        // di sistema (23u in tutto) stanno al centro dello spazio libero fra l'immagine e triangolo/cerchio
        float freeTop = imageBottom, freeBottom = H - 4f - 27f - 3f - 27f - 3f - 14f;
        float top = Math.max(imageBottom + 4f, (freeTop + freeBottom) / 2f - 11.5f);
        set("L2", 2 * u, top * u, 20 * u, (top + 10) * u);
        set("L1", 22 * u, top * u, 40 * u, (top + 10) * u);
        set("R1", w - 40 * u, top * u, w - 22 * u, (top + 10) * u);
        set("R2", w - 20 * u, top * u, w - 2 * u, (top + 10) * u);
        float row = top + 14, bw = 21f, gap = 3f, x0 = (100f - 4 * bw - 3 * gap) / 2f;
        String[] names = {"SALVA", "SELECT", "START", "DEBUG"};
        for (int i = 0; i < names.length; ++i) {
            float l = x0 + i * (bw + gap);
            set(names[i], l * u, row * u, (l + bw) * u, (row + 9) * u);
        }
        set("GIRO", -1, -1, -1, -1);  // non c'è
        // colonna di destra, dal basso: GAS, FRENO, triangolo e cerchio
        float pedal = 27f, space = 3f, left = 100f - 3f - 36f, right = 100f - 3f;
        float gasBottom = H - 4f, gasTop = gasBottom - pedal;
        float brakeBottom = gasTop - space, brakeTop = brakeBottom - pedal;
        set("✕", left * u, gasTop * u, right * u, gasBottom * u);
        set("□", left * u, brakeTop * u, right * u, brakeBottom * u);
        float half = (right - left) / 2f, g = 2f, bh = 14f;
        set("△", left * u, (brakeTop - space - bh) * u, (left + half - g / 2f) * u, (brakeTop - space) * u);
        set("○", (left + half + g / 2f) * u, (brakeTop - space - bh) * u, right * u, (brakeTop - space) * u);
        // analogico a sinistra, centrato sullo spazio fra FRENO e GAS
        mStickR = 17 * u;
        mStickCx = (3f + 20f) * u;
        mStickCy = (gasTop - space / 2f) * u;
    }

    private void set(String label, float l, float t, float r, float b) {
        for (Control c : mControls)
            if (c.label.equals(label)) c.box.set(l, t, r, b);
    }

    // ------------------------------------------------------------------------------------------------ disegno

    @Override
    protected void onDraw(Canvas canvas) {
        if (mShowFps) {  // in alto a sinistra, sotto L2
            String t = mFps > 0 ? String.format(java.util.Locale.ROOT, "%.0f FPS", mFps) : "— FPS";
            float pad = mFpsText.getTextSize() * 0.35f, x = mFpsX, y = mFpsY;
            mFpsBox.set(x, y, x + mFpsText.measureText(t) + 2 * pad, y + mFpsText.getTextSize() + 2 * pad);
            canvas.drawRoundRect(mFpsBox, pad, pad, mFpsBack);
            canvas.drawText(t, x + pad, y + pad - mFpsText.ascent() * 0.92f, mFpsText);
        }
        for (Control c : mControls) {
            if (mHidden || (mPortrait && c.gyro)) continue;
            boolean lit = c.down || (c.gyro && mGyroOn && !mHidden);
            mFill.setColor(lit ? 0x70FFFFFF : 0x28FFFFFF);
            mLine.setColor(0x90FFFFFF);
            float rad = Math.min(c.box.width(), c.box.height()) * 0.25f;
            canvas.drawRoundRect(c.box, rad, rad, mFill);
            canvas.drawRoundRect(c.box, rad, rad, mLine);
            float ty = c.box.centerY() - (mText.descent() + mText.ascent()) / 2f;
            if (c.mask == SQUARE || c.mask == CROSS) {  // i pedali: solo il simbolo, grande
                float size = mText.getTextSize();
                mText.setTextSize(Math.min(c.box.width(), c.box.height()) * BIG_SYMBOL);
                float by = c.box.centerY() - (mText.descent() + mText.ascent()) / 2f;
                canvas.drawText(c.label, c.box.centerX(), by, mText);
                mText.setTextSize(size);
            } else {
                canvas.drawText(c.label, c.box.centerX(), ty, mText);
            }
        }
        if (mHidden) return;
        // analogico: la base e la levetta
        mFill.setColor(0x20FFFFFF);
        mLine.setColor(0x90FFFFFF);
        canvas.drawCircle(mStickCx, mStickCy, mStickR, mFill);
        canvas.drawCircle(mStickCx, mStickCy, mStickR, mLine);
        mFill.setColor(mStickPointer >= 0 ? 0x90FFFFFF : 0x50FFFFFF);
        canvas.drawCircle(mStickCx + mStickX * mStickR, mStickCy + mStickY * mStickR, mStickR * 0.42f, mFill);
        // indicatore dello sterzo sotto GIRO
        if (mGyroOn && !mPortrait) {
            RectF g = mGyroButton.box;
            float y = g.bottom + g.height() * 0.35f, half = g.width() * 1.2f;
            mLine.setColor(0x90FFFFFF);
            canvas.drawLine(g.centerX() - half, y, g.centerX() + half, y, mLine);
            mFill.setColor(0xC0FFC040);
            canvas.drawCircle(g.centerX() + mSteer * half, y, g.height() * 0.22f, mFill);
        }
    }

    // ------------------------------------------------------------------------------------------------ tocchi

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        int index = e.getActionIndex();
        // l'analogico è del dito che lo ha toccato per primo, anche quando poi esce dal cerchio
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (!mHidden && mStickPointer < 0 && Math.hypot(e.getX(index) - mStickCx, e.getY(index) - mStickCy) <= mStickR * 1.3f) {
                mStickPointer = e.getPointerId(index);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
        }
        if (action == MotionEvent.ACTION_CANCEL) releaseStick();
        if ((action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) && e.getPointerId(index) == mStickPointer) releaseStick();
        if (mStickPointer >= 0) {
            int i = e.findPointerIndex(mStickPointer);
            if (i >= 0) moveStick(e.getX(i), e.getY(i));
        }

        int lifted = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) ? index : -1;
        boolean cancel = action == MotionEvent.ACTION_CANCEL;
        int buttons = 0;
        boolean gyroTouched = false;
        for (Control c : mControls) {
            boolean was = c.down;
            c.down = false;
            if (!cancel && !mHidden && !(mPortrait && c.gyro))
                for (int i = 0; i < e.getPointerCount(); ++i) {
                    if (i == lifted || e.getPointerId(i) == mStickPointer) continue;
                    if (hit(c, e.getX(i), e.getY(i))) c.down = true;
                }
            if (c.down) buttons |= c.mask;
            if (c.down && !was) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (c.gyro) gyroTouched = true;
                if (c.action != null) post(c.action);  // dopo questo tocco (il menu di debug apre una finestra)
            }
        }
        if (gyroTouched) {
            mGyroOn = !mGyroOn;
            mCalibrate = true;  // riaccendendolo, la posizione attuale è il nuovo centro
            mSteer = 0;
        }
        mButtons = buttons;
        send();
        invalidate();
        return true;  // i tocchi non arrivano al gioco come mouse
    }

    private void moveStick(float x, float y) {
        float dx = (x - mStickCx) / mStickR, dy = (y - mStickCy) / mStickR;
        float len = (float) Math.hypot(dx, dy);
        if (len > 1f) {
            dx /= len;
            dy /= len;
            len = 1f;
        }
        if (len < STICK_DEAD_ZONE) {
            dx = 0;
            dy = 0;
        } else {  // la zona morta non toglie corsa: dal bordo della zona morta al bordo del cerchio si va da 0 a 1
            float scale = (len - STICK_DEAD_ZONE) / (1f - STICK_DEAD_ZONE) / len;
            dx *= scale;
            dy *= scale;
        }
        mStickX = dx;
        mStickY = dy;
    }

    private void releaseStick() {
        mStickPointer = -1;
        mStickX = 0;
        mStickY = 0;
    }

    private static boolean hit(Control c, float x, float y) {
        // l'area sensibile è un po' più grande del disegno
        float mx = c.box.width() * 0.12f, my = c.box.height() * 0.12f;
        return x >= c.box.left - mx && x <= c.box.right + mx && y >= c.box.top - my && y <= c.box.bottom + my;
    }

    // ------------------------------------------------------------------------------------------------ giroscopio

    @Override
    public void onSensorChanged(SensorEvent event) {
        float gx = event.values[0], gy = event.values[1];
        if (mRawAccelerometer) {  // senza il sensore di gravità: l'accelerometro filtrato toglie le scosse
            mGx += (gx - mGx) * 0.2f;
            mGy += (gy - mGy) * 0.2f;
            gx = mGx;
            gy = mGy;
        }
        float len = (float) Math.hypot(gx, gy);
        if (len < 1f) return;  // telefono quasi orizzontale: la rotazione non si misura
        gx /= len;
        gy /= len;
        if (mCalibrate) {
            mCenterX = gx;
            mCenterY = gy;
            mCalibrate = false;
        }
        // angolo con segno tra il centro e la gravità di adesso, nel piano dello schermo: positivo = telefono
        // ruotato in senso orario = sterzo a destra (vale in qualsiasi orientamento, è relativo al centro)
        double deg = Math.toDegrees(Math.atan2(mCenterX * gy - mCenterY * gx, mCenterX * gx + mCenterY * gy));
        double mag = Math.abs(deg) <= DEAD_ZONE_DEG ? 0 : (Math.abs(deg) - DEAD_ZONE_DEG) / (FULL_LOCK_DEG - DEAD_ZONE_DEG);
        float target = (float) (Math.signum(deg) * Math.min(1.0, mag));
        mSteer += (target - mSteer) * 0.5f;
        if (Math.abs(mSteer) < 0.002f) mSteer = 0;
        send();
        if (mGyroOn) invalidate();
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private void send() {
        if (!mNativeReady) return;
        try {
            boolean steer = mGyroOn && !mHidden && !mPortrait;  // in verticale lo sterzo col giroscopio è spento
            nativeSetPad(mButtons, steer, steer ? mSteer : 0f, mStickPointer >= 0, mStickX, mStickY);
        } catch (UnsatisfiedLinkError notLoaded) {
            mNativeReady = false;  // libmain.so non caricata: SDL mostra già l'errore
        }
    }
}
