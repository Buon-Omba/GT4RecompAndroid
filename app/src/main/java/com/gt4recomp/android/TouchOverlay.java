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
 * In basso FRENO (quadrato) a sinistra e GAS (croce) a destra; a metà la croce direzionale e i quattro tasti
 * per i menu; in alto L1/L2, R1/R2, SELECT, START e GIRO (sterzo col giroscopio acceso/spento: quando si
 * accende, la posizione del telefono in quel momento diventa il centro). Lo sterzo è la rotazione del
 * telefono tenuto come un volante, attorno all'asse perpendicolare allo schermo, rispetto al centro:
 * zona morta di 2 gradi, sterzata piena a 30. Va sulla levetta sinistra del controller.
 *
 * Lo stato va al codice nativo con nativeSetPad (android_touch.cpp), letto a ogni fotogramma.
 */
public class TouchOverlay extends View implements SensorEventListener {
    // bit del controller PS2 (window.cpp, enum Button)
    static final int SELECT = 1, START = 1 << 3, UP = 1 << 4, RIGHT = 1 << 5, DOWN = 1 << 6, LEFT = 1 << 7;
    static final int L2 = 1 << 8, R2 = 1 << 9, L1 = 1 << 10, R1 = 1 << 11;
    static final int TRIANGLE = 1 << 12, CIRCLE = 1 << 13, CROSS = 1 << 14, SQUARE = 1 << 15;

    static final float DEAD_ZONE_DEG = 2f, FULL_LOCK_DEG = 30f;

    private static native void nativeSetPad(int buttons, boolean steerOn, float steer, float lookX, float lookY);

    private static final class Control {
        final String label;
        final int mask;
        final boolean round, gyro;
        final RectF box = new RectF();
        boolean down;

        Control(String label, int mask, boolean round, boolean gyro) {
            this.label = label;
            this.mask = mask;
            this.round = round;
            this.gyro = gyro;
        }
    }

    private final ArrayList<Control> mControls = new ArrayList<>();
    private final Control mGyroButton;
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG), mLine = new Paint(Paint.ANTI_ALIAS_FLAG), mText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SensorManager mSensors;
    private final Sensor mGravity;
    private final boolean mRawAccelerometer;

    private int mButtons;
    private boolean mGyroOn = true, mCalibrate = true, mNativeReady = true;
    private float mCenterX, mCenterY = 1f, mGx, mGy, mSteer;

    public TouchOverlay(Context context) {
        super(context);
        mControls.add(new Control("L2", L2, false, false));
        mControls.add(new Control("L1", L1, false, false));
        mControls.add(new Control("R1", R1, false, false));
        mControls.add(new Control("R2", R2, false, false));
        mControls.add(new Control("SELECT", SELECT, false, false));
        mGyroButton = new Control("GIRO", 0, false, true);
        mControls.add(mGyroButton);
        mControls.add(new Control("START", START, false, false));
        mControls.add(new Control("▲", UP, false, false));
        mControls.add(new Control("▼", DOWN, false, false));
        mControls.add(new Control("◀", LEFT, false, false));
        mControls.add(new Control("▶", RIGHT, false, false));
        mControls.add(new Control("△", TRIANGLE, true, false));
        mControls.add(new Control("○", CIRCLE, true, false));
        mControls.add(new Control("✕", CROSS, true, false));
        mControls.add(new Control("□", SQUARE, true, false));
        mControls.add(new Control("FRENO □", SQUARE, false, false));
        mControls.add(new Control("GAS ✕", CROSS, false, false));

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

    void start() {
        mCalibrate = true;
        if (mSensors != null && mGravity != null) mSensors.registerListener(this, mGravity, SensorManager.SENSOR_DELAY_GAME);
        send();
    }

    void stop() {
        if (mSensors != null) mSensors.unregisterListener(this);
        mButtons = 0;
        mSteer = 0;
        for (Control c : mControls) c.down = false;
        send();
    }

    // ------------------------------------------------------------------------------------------------ disposizione

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float u = h / 100f;  // un centesimo dell'altezza: i comandi hanno la stessa misura su ogni schermo
        mText.setTextSize(5f * u);
        mLine.setStrokeWidth(Math.max(2f, 0.5f * u));
        set("L2", 2 * u, 3 * u, 20 * u, 13 * u);
        set("L1", 22 * u, 3 * u, 40 * u, 13 * u);
        set("R1", w - 40 * u, 3 * u, w - 22 * u, 13 * u);
        set("R2", w - 20 * u, 3 * u, w - 2 * u, 13 * u);
        float mid = w / 2f;
        set("SELECT", mid - 31 * u, 3 * u, mid - 13 * u, 12 * u);
        set("GIRO", mid - 9 * u, 3 * u, mid + 9 * u, 12 * u);
        set("START", mid + 13 * u, 3 * u, mid + 31 * u, 12 * u);
        // croce direzionale
        float dx = 22 * u, dy = 45 * u, a = 6.5f * u, b = 19.5f * u;
        set("▲", dx - a, dy - b, dx + a, dy - a);
        set("▼", dx - a, dy + a, dx + a, dy + b);
        set("◀", dx - b, dy - a, dx - a, dy + a);
        set("▶", dx + a, dy - a, dx + b, dy + a);
        // tasti dei menu
        float fx = w - 22 * u, fy = 45 * u, d = 13 * u, r = 7 * u;
        set("△", fx - r, fy - d - r, fx + r, fy - d + r);
        set("○", fx + d - r, fy - r, fx + d + r, fy + r);
        set("✕", fx - r, fy + d - r, fx + r, fy + d + r);
        set("□", fx - d - r, fy - r, fx - d + r, fy + r);
        // pedali
        set("FRENO □", 3 * u, 68 * u, 36 * u, 97 * u);
        set("GAS ✕", w - 36 * u, 68 * u, w - 3 * u, 97 * u);
    }

    private void set(String label, float l, float t, float r, float b) {
        for (Control c : mControls)
            if (c.label.equals(label)) c.box.set(l, t, r, b);
    }

    // ------------------------------------------------------------------------------------------------ disegno

    @Override
    protected void onDraw(Canvas canvas) {
        for (Control c : mControls) {
            boolean lit = c.down || (c.gyro && mGyroOn);
            mFill.setColor(lit ? 0x70FFFFFF : 0x28FFFFFF);
            mLine.setColor(0x90FFFFFF);
            float rad = Math.min(c.box.width(), c.box.height()) * 0.25f;
            if (c.round) {
                canvas.drawOval(c.box, mFill);
                canvas.drawOval(c.box, mLine);
            } else {
                canvas.drawRoundRect(c.box, rad, rad, mFill);
                canvas.drawRoundRect(c.box, rad, rad, mLine);
            }
            float ty = c.box.centerY() - (mText.descent() + mText.ascent()) / 2f;
            canvas.drawText(c.label, c.box.centerX(), ty, mText);
        }
        // indicatore dello sterzo sotto GIRO
        if (mGyroOn) {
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
        int lifted = (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP) ? e.getActionIndex() : -1;
        boolean cancel = action == MotionEvent.ACTION_CANCEL;
        int buttons = 0;
        boolean gyroTouched = false;
        for (Control c : mControls) {
            boolean was = c.down;
            c.down = false;
            if (!cancel)
                for (int i = 0; i < e.getPointerCount(); ++i) {
                    if (i == lifted) continue;
                    if (hit(c, e.getX(i), e.getY(i))) c.down = true;
                }
            if (c.down) buttons |= c.mask;
            if (c.down && !was) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (c.gyro) gyroTouched = true;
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
            nativeSetPad(mButtons, mGyroOn, mGyroOn ? mSteer : 0f, 0f, 0f);
        } catch (UnsatisfiedLinkError notLoaded) {
            mNativeReady = false;  // libmain.so non caricata: SDL mostra già l'errore
        }
    }
}
