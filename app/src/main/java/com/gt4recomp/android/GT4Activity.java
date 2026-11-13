package com.gt4recomp.android;

import android.app.AlertDialog;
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
public class GT4Activity extends SDLActivity implements TouchOverlay.Actions {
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
        smallerSurface();
        if (mLayout != null) {
            mOverlay = new TouchOverlay(this, this);
            mLayout.addView(mOverlay, new RelativeLayout.LayoutParams(
                    RelativeLayout.LayoutParams.MATCH_PARENT, RelativeLayout.LayoutParams.MATCH_PARENT));
        }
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
        if (mOverlay != null) mOverlay.start();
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

    /** gt4/env.txt: le variabili d'ambiente lette all'avvio (android_main.cpp). */
    private File envFile() throws Exception {
        return new File(Game.gameDir(this), "env.txt");
    }

    /** Il frame skip è acceso salvo PS2_FRAMESKIP=0 in env.txt (android_main.cpp lo accende come predefinito). */
    private boolean frameSkipOn() {
        try {
            File f = envFile();
            if (!f.exists()) return true;
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8))
                if (line.trim().startsWith("PS2_FRAMESKIP=")) return !line.trim().equals("PS2_FRAMESKIP=0");
        } catch (Exception ignored) {
        }
        return true;
    }

    private void setFrameSkip(boolean on) {
        try {
            File f = envFile();
            List<String> lines = new ArrayList<>();
            if (f.exists())
                for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8))
                    if (!line.trim().startsWith("PS2_FRAMESKIP=")) lines.add(line);
            lines.add("PS2_FRAMESKIP=" + (on ? "1" : "0"));
            Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
            Toast.makeText(this, "Frame skip " + (on ? "acceso" : "spento") + ": vale dal prossimo avvio del gioco", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Log.e(TAG, "env.txt", e);
            Toast.makeText(this, "Non riesco a scrivere env.txt", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void openDebugMenu() {
        final boolean skip = frameSkipOn();
        final boolean hidden = mOverlay != null && mOverlay.hidden();
        File newest = newestQuickState();
        final String[] items = {
            "Salva lo stato (salvataggio rapido)",
            newest != null ? "Carica l'ultimo stato salvato" : "Carica l'ultimo stato salvato (nessuno finora)",
            "Filtro dell'immagine: il prossimo",
            skip ? "Frame skip: acceso → spegnilo (dal prossimo avvio)" : "Frame skip: spento → accendilo (dal prossimo avvio)",
            hidden ? "Mostra i comandi a schermo" : "Nascondi i comandi a schermo (resta DEBUG)",
            "Esci dal gioco",
        };
        new AlertDialog.Builder(this)
            .setTitle("Debug")
            .setItems(items, (dialog, which) -> {
                switch (which) {
                case 0: quickSave(); break;
                case 1:
                    if (newestQuickState() == null) Toast.makeText(this, "Nessuno stato salvato", Toast.LENGTH_SHORT).show();
                    else pressKey(KeyEvent.KEYCODE_F8);
                    break;
                case 2: pressKey(KeyEvent.KEYCODE_F2); break;
                case 3: setFrameSkip(!skip); break;
                case 4: if (mOverlay != null) mOverlay.setHidden(!hidden); break;
                case 5: finish(); break;
                }
            })
            .setNegativeButton("Chiudi", null)
            .show();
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
