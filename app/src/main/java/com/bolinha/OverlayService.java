package com.bolinha;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

public class OverlayService extends Service {
    private WindowManager wm;
    private BallView ball;
    private LinearLayout panel;
    private TextView answer;
    private WindowManager.LayoutParams ballPos;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private JSONArray history = new JSONArray();
    private boolean busy;

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("bolinha", "Bolinha", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "bolinha")
                .setContentTitle("A Bolinha está na tela")
                .setSmallIcon(android.R.drawable.star_on).build();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(1, n);
        }
        wm = getSystemService(WindowManager.class);
        createPanel();
        createBall();
    }

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    private WindowManager.LayoutParams params(int w, int h, int flags) {
        return new WindowManager.LayoutParams(w, h,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT);
    }

    private void createBall() {
        ball = new BallView(this);
        ballPos = params(dp(90), dp(100), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        ballPos.gravity = Gravity.TOP | Gravity.START;
        ballPos.x = getResources().getDisplayMetrics().widthPixels - dp(100);
        ballPos.y = getResources().getDisplayMetrics().heightPixels / 2;
        int slop = ViewConfiguration.get(this).getScaledTouchSlop();

        ball.setOnTouchListener((v, e) -> {
            float[] s = (float[]) v.getTag();
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                v.setTag(new float[]{e.getRawX(), e.getRawY(), ballPos.x, ballPos.y, 0});
            } else if (s != null && e.getAction() == MotionEvent.ACTION_MOVE) {
                float dx = e.getRawX() - s[0], dy = e.getRawY() - s[1];
                if (Math.hypot(dx, dy) > slop) s[4] = 1;
                if (s[4] == 1) {
                    ballPos.x = (int) (s[2] + dx);
                    ballPos.y = (int) (s[3] + dy);
                    wm.updateViewLayout(ball, ballPos);
                }
            } else if (s != null && e.getAction() == MotionEvent.ACTION_UP && s[4] == 0) {
                ball.jump();
                togglePanel();
            }
            return true;
        });
        wm.addView(ball, ballPos);
    }

    private void createPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFFFFFFFF);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(3), 0xFFFF8A1E);
        panel.setBackground(bg);

        answer = new TextView(this);
        answer.setText("Oi! Me pergunta alguma coisa :)");
        answer.setTextColor(0xFF222222);
        answer.setTextSize(16);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(answer);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, dp(160)));

        EditText input = new EditText(this);
        input.setHint("Escreve aqui...");
        input.setTextColor(0xFF222222);
        input.setHintTextColor(0xFF888888);
        input.setMaxLines(3);
        panel.addView(input);

        LinearLayout row = new LinearLayout(this);
        Button close = new Button(this);
        close.setText("Fechar");
        close.setOnClickListener(v -> togglePanel());
        Button send = new Button(this);
        send.setText("Enviar");
        send.setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            if (q.isEmpty() || busy) return;
            input.setText("");
            ask(q);
        });
        row.addView(close, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(send, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(row);
    }

    private void togglePanel() {
        if (panel.isAttachedToWindow()) {
            wm.removeView(panel);
        } else {
            WindowManager.LayoutParams p = params(
                    getResources().getDisplayMetrics().widthPixels - dp(32),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL);
            p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            p.y = dp(60);
            wm.addView(panel, p);
        }
    }

    private void ask(String question) {
        String key = getSharedPreferences("bolinha", MODE_PRIVATE).getString("key", "");
        if (key.isEmpty()) {
            answer.setText("Falta a chave! Abre o app Bolinha, cola a chave e me chama de novo.");
            return;
        }
        busy = true;
        ball.setThinking(true);
        answer.setText("Hmm, deixa eu pensar...");
        final String past = history.toString();
        new Thread(() -> {
            String reply;
            JSONArray next = null;
            try {
                JSONArray talk = new JSONArray(past);
                talk.put(message("user", question));
                JSONObject body = new JSONObject()
                        .put("systemInstruction", new JSONObject().put("parts", new JSONArray().put(
                                new JSONObject().put("text", "Você é a Bolinha, um mascote laranja fofo e divertido. "
                                        + "Responda em português, de forma curta, simples e sem formatação."))))
                        .put("contents", talk);
                HttpURLConnection c = (HttpURLConnection) new URL(
                        "https://generativelanguage.googleapis.com/v1beta/models/gemini-flash-latest:generateContent")
                        .openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("x-goog-api-key", key);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
                int code = c.getResponseCode();
                if (code == 200) {
                    JSONArray parts = new JSONObject(read(c.getInputStream())).getJSONArray("candidates")
                            .getJSONObject(0).getJSONObject("content").getJSONArray("parts");
                    StringBuilder text = new StringBuilder();
                    for (int i = 0; i < parts.length(); i++) text.append(parts.getJSONObject(i).optString("text"));
                    reply = text.toString().trim();
                    talk.put(message("model", reply));
                    while (talk.length() > 12) talk.remove(0);
                    next = talk;
                } else if (code == 429) {
                    reply = "Cansei um pouquinho: o limite grátis acabou por agora. Tenta mais tarde!";
                } else {
                    reply = "Deu erro " + code + ". Confere se a chave está certa.";
                }
            } catch (Exception e) {
                reply = "Não consegui responder. A internet está funcionando?";
            }
            final String text = reply;
            final JSONArray saved = next;
            ui.post(() -> {
                if (saved != null) history = saved;
                busy = false;
                ball.setThinking(false);
                ball.jump();
                answer.setText(text);
            });
        }).start();
    }

    private static JSONObject message(String role, String text) throws Exception {
        return new JSONObject().put("role", role)
                .put("parts", new JSONArray().put(new JSONObject().put("text", text)));
    }

    private static String read(InputStream in) {
        try (Scanner s = new Scanner(in, "UTF-8")) {
            return s.useDelimiter("\\A").hasNext() ? s.next() : "";
        }
    }

    @Override public void onDestroy() {
        if (panel.isAttachedToWindow()) wm.removeView(panel);
        if (ball.isAttachedToWindow()) wm.removeView(ball);
        super.onDestroy();
    }
}
