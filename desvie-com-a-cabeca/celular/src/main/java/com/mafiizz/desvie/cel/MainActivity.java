package com.mafiizz.desvie.cel;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        t.setText("Desvie com a Cabeça\n\nEtapa 1: a leitura do QR Code chega na próxima etapa.\n\nO vídeo da câmera nunca sairá do celular.");
        t.setTextSize(22); t.setGravity(Gravity.CENTER); t.setPadding(40, 40, 40, 40);
        setContentView(t);
    }
}
