package com.gt4recomp.android;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Dove stanno i file del gioco. Tutto nella cartella dell'app sulla memoria del telefono
 * (Android/data/com.gt4recomp.android/files), raggiungibile anche dal PC via USB:
 *   *.iso            l'immagine del disco, se la si copia qui (altrimenti si sceglie con il selettore)
 *   gt4/core.elf     il programma del gioco (dall'APK)
 *   gt4/gt4.ps2      la memory card; gt4/keys.ini, i salvataggi rapidi e i log accanto
 */
final class Game {
    private static final String PREFS = "gt4";
    private static final String DISC_URI = "disc_uri";

    private Game() {}

    static File base(Context c) {
        File f = c.getExternalFilesDir(null);
        return f != null ? f : c.getFilesDir();
    }

    static File gameDir(Context c) {
        File d = new File(base(c), "gt4");
        d.mkdirs();
        // il ricompilatore riconosce la cartella del gioco da entries.txt
        File entries = new File(d, "entries.txt");
        try {
            if (!entries.exists()) entries.createNewFile();
        } catch (IOException ignored) {
        }
        return d;
    }

    /** core.elf copiato dall'APK alla prima apertura (e di nuovo se l'APK ne porta uno diverso). */
    static File coreElf(Context c) throws IOException {
        File out = new File(gameDir(c), "core.elf");
        long size = -1;  // core.elf non è compresso nell'APK (build.gradle: noCompress), quindi openFd ne dà la lunghezza
        try (AssetFileDescriptor fd = c.getAssets().openFd("core.elf")) {
            size = fd.getLength();
        } catch (IOException compressed) {
            // dimensione sconosciuta: si copia di nuovo
        }
        if (out.exists() && size >= 0 && out.length() == size) return out;
        File tmp = new File(out.getPath() + ".tmp");
        try (InputStream in = c.getAssets().open("core.elf"); OutputStream o = new FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
        }
        if (!tmp.renameTo(out)) throw new IOException("core.elf non copiato");
        return out;
    }

    /** Un'immagine .iso messa nella cartella dell'app, se c'è. */
    static File discInFolder(Context c) {
        File[] files = base(c).listFiles();
        if (files == null) return null;
        for (File f : files)
            if (f.isFile() && f.getName().toLowerCase().endsWith(".iso")) return f;
        return null;
    }

    static Uri savedDiscUri(Context c) {
        String s = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(DISC_URI, null);
        return s == null ? null : Uri.parse(s);
    }

    static void saveDiscUri(Context c, Uri uri) {
        SharedPreferences.Editor e = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        e.putString(DISC_URI, uri.toString());
        e.apply();
    }

    static boolean hasDisc(Context c) {
        if (discInFolder(c) != null) return true;
        Uri uri = savedDiscUri(c);
        if (uri == null) return false;
        try {
            c.getContentResolver().openFileDescriptor(uri, "r").close();
            return true;
        } catch (Exception gone) {
            return false;
        }
    }
}
