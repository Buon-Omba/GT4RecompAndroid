package com.gt4recomp.android;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Prima schermata: se l'immagine del disco è già nota (o c'è un .iso nella cartella dell'app) parte
 * subito il gioco, altrimenti la si sceglie con il selettore di Android. La scelta resta salvata.
 */
public class SetupActivity extends Activity {
    private static final int PICK_DISC = 1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Game.hasDisc(this)) {
            startGame();
            return;
        }
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(Color.BLACK);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        TextView text = new TextView(this);
        text.setTextColor(Color.WHITE);
        text.setTextSize(18);
        text.setGravity(Gravity.CENTER);
        text.setText("Gran Turismo 4\n\nScegli l'immagine del tuo disco di GT4 PAL (.iso).\n"
                + "In alternativa copiala con il PC nella cartella\nAndroid/data/" + getPackageName() + "/files");
        box.addView(text);

        Button pick = new Button(this);
        pick.setText("Scegli l'immagine del disco");
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, PICK_DISC);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = pad;
        box.addView(pick, lp);
        setContentView(box);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_DISC || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // alcuni fornitori non danno permessi permanenti: vale per questa volta
        }
        Game.saveDiscUri(this, uri);
        startGame();
    }

    private void startGame() {
        startActivity(new Intent(this, GT4Activity.class));
        finish();
    }
}
