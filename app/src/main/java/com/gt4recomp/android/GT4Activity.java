package com.gt4recomp.android;

import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.Toast;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.RelativeLayout;

import org.libsdl.app.SDLActivity;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Il gioco: SDLActivity carica libSDL2.so e libmain.so e chiama SDL_main con getArguments().
 * Sopra la superficie del gioco c'è la TouchOverlay (comandi touch e sterzo col giroscopio), con SALVA e DEBUG.
 *
 * Il salvataggio e il caricamento rapido sono quelli del runtime (F5 e F8 sul PC, window.cpp): arrivano al gioco come tasti
 * della tastiera, attraverso SDL. Il menu di debug è una finestra di Android.
 */
public class GT4Activity extends SDLActivity implements TouchOverlay.Actions, DebugMenu.Host {
    private static final String TAG = "GT4";
    // l'immagine scelta con il selettore di Android resta aperta finché il gioco gira: il codice nativo la legge
    // da /proc/self/fd/<n>
    private static ParcelFileDescriptor sDisc;
    private TouchOverlay mOverlay;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // tutto lo schermo, anche la zona del foro della fotocamera
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setAttributes(lp);
        immersive();
        applyOrientation();
        smallerSurface();
        if (mLayout != null) {
            mOverlay = new TouchOverlay(this, this);
            mLayout.addView(mOverlay, new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        }
        // in verticale la superficie del gioco è una striscia 16:9 in cima, sotto la fotocamera; in orizzontale tutto lo schermo.
        // Il runtime ridisegna alla nuova misura come quando si ruota (SDL manda il cambio di misura della finestra).
        if (mLayout != null) mLayout.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeSurface(r - l, b - t));
    }

    /**
     * Prova (spenta): la superficie del gioco più piccola dello schermo (es. 540 righe, larghezza in proporzione): l'ultimo passaggio della GPU
     * lavorerebbe su un quarto dei pixel. Misurato: +1% di velocità, e il runtime continua a disegnare per la misura della finestra
     * (immagine in un angolo), quindi resta spenta. gt4/display.txt con un'altezza la riattiva per le prove.
     */
    private void smallerSurface() {
        if (mSurface == null) return;
        int height = 0;  // spento: il runtime disegna per la misura della finestra, non della superficie (immagine in un angolo)
        try {
            java.io.File f = new java.io.File(Game.gameDir(this), "display.txt");
            if (f.exists()) height = Integer.parseInt(new String(java.nio.file.Files.readAllBytes(f.toPath())).trim());
        } catch (Exception ignored) {
        }
        if (height <= 0) return;
        android.util.DisplayMetrics m = new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        int longSide = Math.max(m.widthPixels, m.heightPixels), shortSide = Math.min(m.widthPixels, m.heightPixels);
        if (height >= shortSide) return;
        int width = Math.round((float) longSide * height / shortSide) & ~1;
        mSurface.getHolder().setFixedSize(width, height);
        Log.i(TAG, "superficie del gioco " + width + "x" + height);
    }

    /** Schermo intero: barre di sistema nascoste, tornano per un momento scorrendo dal bordo. */
    private void immersive() {
        getWindow().setDecorFitsSystemWindows(false);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c == null) return;
        c.hide(WindowInsets.Type.systemBars());
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) immersive();  // SDL o il sistema possono averle rimesse
    }

    @Override
    protected void onResume() {
        super.onResume();
        immersive();
        if (mOverlay != null) {
            mOverlay.start();
            mOverlay.setFpsShown(fpsShown());
        }
        applyFpsCap();
    }

    @Override
    protected void onPause() {
        if (mOverlay != null) mOverlay.stop();
        super.onPause();
    }

    // ------------------------------------------------------------------------------------------------ salvataggio e menu di debug

    private final Handler mHandler = new Handler(Looper.getMainLooper());

    /** Un tasto della tastiera al gioco (SDL lo traduce: KEYCODE_F5 diventa F5 per window.cpp). */
    private void pressKey(int keyCode) {
        try {
            SDLActivity.onNativeKeyDown(keyCode);
            mHandler.postDelayed(() -> SDLActivity.onNativeKeyUp(keyCode), 120);
        } catch (UnsatisfiedLinkError notLoaded) {
            Toast.makeText(this, "Il gioco non è ancora partito", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void quickSave() {
        final long asked = System.currentTimeMillis();
        pressKey(KeyEvent.KEYCODE_F5);
        // il runtime scrive gt4/states/quick_<data>_f<fotogramma>.state alla fine del fotogramma: dopo un momento si guarda se c'è
        mHandler.postDelayed(() -> {
            File newest = newestQuickState();
            boolean saved = newest != null && newest.lastModified() >= asked - 1000;
            Toast.makeText(this, saved ? "Stato salvato" : "Salvataggio non riuscito (vedi il log GT4)", Toast.LENGTH_SHORT).show();
        }, 2500);
    }

    private File newestQuickState() {
        try {
            File[] files = new File(Game.gameDir(this), "states").listFiles((dir, name) -> name.startsWith("quick_") && name.endsWith(".state"));
            File newest = null;
            if (files != null)
                for (File f : files)
                    if (newest == null || f.lastModified() > newest.lastModified()) newest = f;
            return newest;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void quickLoad() {
        if (newestQuickState() == null) {
            Toast.makeText(this, "Nessuno stato salvato", Toast.LENGTH_SHORT).show();
            return;
        }
        pressKey(KeyEvent.KEYCODE_F8);
    }

    // --- impostazioni del menu di debug: FPS e limite nelle preferenze dell'app, frame skip e filtro in env.txt (letti all'avvio
    // del runtime, android_main.cpp); il limite e il filtro cambiano anche subito, attraverso il codice nativo (TouchOverlay)

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences("debug", MODE_PRIVATE);
    }

    /** gt4/env.txt: le variabili d'ambiente lette all'avvio (android_main.cpp). */
    private File envFile() throws Exception {
        return new File(Game.gameDir(this), "env.txt");
    }

    private String envValue(String name) {
        try {
            File f = envFile();
            if (!f.exists()) return null;
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8))
                if (line.trim().startsWith(name + "=")) return line.trim().substring(name.length() + 1);
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Riscrive env.txt con name=value al posto della riga che c'era (le altre righe restano). */
    private boolean setEnvValue(String name, String value) {
        try {
            File f = envFile();
            List<String> lines = new ArrayList<>();
            if (f.exists())
                for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8))
                    if (!line.trim().startsWith(name + "=")) lines.add(line);
            lines.add(name + "=" + value);
            Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "env.txt", e);
            Toast.makeText(this, "Non riesco a scrivere env.txt", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    @Override
    public boolean hasSavedState() {
        return newestQuickState() != null;
    }

    @Override
    public boolean fpsShown() {
        return prefs().getBoolean("show_fps", false);
    }

    @Override
    public void setFpsShown(boolean show) {
        prefs().edit().putBoolean("show_fps", show).apply();
        if (mOverlay != null) mOverlay.setFpsShown(show);
    }

    @Override
    public int fpsCap() {
        int cap = prefs().getInt("fps_cap", 0);
        return cap == 25 || cap == 50 ? cap : 0;  // 25, 50 o illimitato (un vecchio 30 o 60 vale illimitato)
    }

    @Override
    public void setFpsCap(int cap) {
        prefs().edit().putInt("fps_cap", cap).apply();
        applyFpsCap();
    }

    private void applyFpsCap() {
        try {
            TouchOverlay.nativeSetFpsCap(fpsCap());
        } catch (UnsatisfiedLinkError notLoaded) {
            // il gioco non è partito: il limite si applica a onResume
        }
    }

    @Override
    public int look() {
        String word = envValue("PS2_LOOK");
        if (word == null) return 0;  // android_main.cpp: crisp se env.txt non dice altro
        for (int i = 0; i < DebugMenu.LOOK_WORDS.length; ++i)
            if (DebugMenu.LOOK_WORDS[i].equals(word)) return i;
        return 0;
    }

    @Override
    public void setLook(int look) {
        if (!setEnvValue("PS2_LOOK", DebugMenu.LOOK_WORDS[look])) return;
        try {
            TouchOverlay.nativeSetLook(look);
        } catch (UnsatisfiedLinkError notLoaded) {
            // vale dal prossimo avvio (env.txt)
        }
    }

    /** Il frame skip è acceso salvo PS2_FRAMESKIP=0 in env.txt (android_main.cpp lo accende come predefinito). */
    @Override
    public boolean frameSkip() {
        return !"0".equals(envValue("PS2_FRAMESKIP"));
    }

    @Override
    public void setFrameSkip(boolean on) {
        if (setEnvValue("PS2_FRAMESKIP", on ? "1" : "0"))
            Toast.makeText(this, "Frame skip " + (on ? "acceso" : "spento") + " dal prossimo avvio dell'app", Toast.LENGTH_SHORT).show();
    }

    @Override
    public boolean portrait() {
        return prefs().getBoolean("portrait", false);
    }

    @Override
    public void setPortrait(boolean portrait) {
        prefs().edit().putBoolean("portrait", portrait).apply();
        applyOrientation();
        if (portrait) Toast.makeText(this, "Interfaccia verticale: il giroscopio è spento", Toast.LENGTH_SHORT).show();
    }

    private void applyOrientation() {
        setRequestedOrientation(portrait() ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                           : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
    }

    private void placeSurface(int width, int height) {
        if (mSurface == null || width <= 0 || height <= 0) return;
        RelativeLayout.LayoutParams want;
        if (height > width) {
            want = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, TouchOverlay.portraitImageHeight(width));
            want.topMargin = TouchOverlay.portraitImageTop(mLayout);
        } else {
            want = new RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT);
        }
        android.view.ViewGroup.LayoutParams now = mSurface.getLayoutParams();
        if (now instanceof RelativeLayout.LayoutParams) {
            RelativeLayout.LayoutParams n = (RelativeLayout.LayoutParams) now;
            if (n.width == want.width && n.height == want.height && n.topMargin == want.topMargin) return;
        }
        final RelativeLayout.LayoutParams set = want;
        mLayout.post(() -> mSurface.setLayoutParams(set));  // non durante il layout in corso
    }

    /** SDL impone l'orizzontale quando crea la finestra (SDL_HINT_ORIENTATIONS, android_main.cpp): la scelta del menu vince. */
    @Override
    public void setOrientationBis(int w, int h, boolean resizable, String hint) {
        applyOrientation();
    }

    @Override
    public void hideControls() {
        if (mOverlay != null) mOverlay.setHidden(true);
        Toast.makeText(this, "Comandi nascosti: tasto Indietro per farli ricomparire", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void exitGame() {
        finish();
    }

    @Override
    public void openDebugMenu() {
        new DebugMenu(this, this).show();
    }

    /** Con i comandi nascosti, una pressione di Indietro li fa ricomparire (e non arriva al gioco). */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && mOverlay != null && mOverlay.hidden()) {
            if (event.getAction() == KeyEvent.ACTION_UP) mOverlay.setHidden(false);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected String[] getLibraries() {
        return new String[] {"SDL2", "main"};
    }

    @Override
    protected String[] getArguments() {
        ArrayList<String> args = new ArrayList<>();
        try {
            File game = Game.gameDir(this);
            File elf = Game.coreElf(this);
            String disc = discPath();
            if (disc == null) {
                Log.e(TAG, "nessuna immagine del disco");
                return new String[0];
            }
            args.add(elf.getAbsolutePath());
            args.add("--disc");
            args.add(disc);
            args.add("--window");
            args.add("--game-dir");
            args.add(game.getAbsolutePath());
            args.add("--memcard");
            args.add(new File(game, "gt4.ps2").getAbsolutePath());
            // GT4 PAL ha cinque lingue: quella del telefono, se c'è
            String lang = Locale.getDefault().getLanguage();
            if (lang.equals("it") || lang.equals("en") || lang.equals("fr") || lang.equals("de") || lang.equals("es")) {
                args.add("--language");
                args.add(lang);
            }
            // lo schermo del telefono è largo: il gioco disegna in 16:9 da sé (non è un ingrandimento)
            args.add("--widescreen");
        } catch (Exception e) {
            Log.e(TAG, "preparazione fallita", e);
            return new String[0];
        }
        return args.toArray(new String[0]);
    }

    private String discPath() throws Exception {
        File inFolder = Game.discInFolder(this);
        if (inFolder != null) return inFolder.getAbsolutePath();
        Uri uri = Game.savedDiscUri(this);
        if (uri == null) return null;
        if (sDisc == null) sDisc = getContentResolver().openFileDescriptor(uri, "r");
        if (sDisc == null) return null;
        return "/proc/self/fd/" + sDisc.getFd();
    }
}
