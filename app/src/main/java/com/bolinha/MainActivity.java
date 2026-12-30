package com.bolinha;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private EditText key;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        SharedPreferences prefs = getSharedPreferences("bolinha", MODE_PRIVATE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(60, 60, 60, 60);

        TextView title = new TextView(this);
        title.setText("Bolinha\n\nCole sua chave da API da OpenAI:");
        title.setTextSize(20);
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        key = new EditText(this);
        key.setHint("chave da API");
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setText(prefs.getString("key", ""));
        box.addView(key);

        Button start = new Button(this);
        start.setText("Chamar a Bolinha");
        start.setOnClickListener(v -> {
            prefs.edit().putString("key", key.getText().toString().trim()).apply();
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Ative a permissão para a Bolinha e volte aqui", Toast.LENGTH_LONG).show();
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
                return;
            }
            if (checkSelfPermission("android.permission.RECORD_AUDIO") != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Permita o microfone e toque de novo", Toast.LENGTH_LONG).show();
                requestPermissions(new String[]{"android.permission.RECORD_AUDIO"}, 2);
                return;
            }
            stopService(new Intent(this, OverlayService.class));
            startForegroundService(new Intent(this, OverlayService.class));
            moveTaskToBack(true);
        });
        box.addView(start);

        Button stop = new Button(this);
        stop.setText("Guardar a Bolinha");
        stop.setOnClickListener(v -> stopService(new Intent(this, OverlayService.class)));
        box.addView(stop);
        setContentView(box);

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
        }
    }
}
