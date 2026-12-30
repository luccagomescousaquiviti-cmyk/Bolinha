package com.bolinha;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.regex.Pattern;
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
    private SpeechRecognizer ears;
    private MediaProjection projection;
    private VirtualDisplay screen;
    private ImageReader reader;
    private static final Pattern SCREEN = Pattern.compile(
            "(\\bv[eê]\\b|veja|\\bver\\b|olh[ae]|analis[ae]).{0,30}\\btela\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("bolinha", "Bolinha", NotificationManager.IMPORTANCE_LOW));
        foreground(false);
        wm = getSystemService(WindowManager.class);
        createPanel();
        createBall();
    }

    private void foreground(boolean capturing) {
        Notification n = new Notification.Builder(this, "bolinha")
                .setContentTitle("A Bolinha está na tela")
                .setSmallIcon(android.R.drawable.star_on).build();
        int type = 0;
        if (Build.VERSION.SDK_INT >= 34) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE;
        if (Build.VERSION.SDK_INT >= 30
                && checkSelfPermission("android.permission.RECORD_AUDIO") == PackageManager.PERMISSION_GRANTED) {
            type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
        }
        if (capturing && Build.VERSION.SDK_INT >= 29) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, type);
        else startForeground(1, n);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "capture".equals(i.getAction())) {
            Intent data = i.getParcelableExtra("data");
            if (i.getIntExtra("result", 0) == Activity.RESULT_OK && data != null) {
                capture(i.getIntExtra("result", 0), data, i.getStringExtra("question"));
            } else {
                busy = false;
                say("Tudo bem, não olhei a tela.");
            }
        }
        return START_NOT_STICKY;
    }

    private void say(String text) {
        answer.setText(text);
        if (!panel.isAttachedToWindow()) togglePanel();
    }

    /** Decide se o pedido precisa de uma foto da tela. */
    private void handle(String q) {
        if (busy) return;
        if (SCREEN.matcher(q).find()) look(q);
        else ask(q, null);
    }

    private void look(String question) {
        if (busy) return;
        busy = true;
        if (panel.isAttachedToWindow()) togglePanel();
        startActivity(new Intent(this, CaptureActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("question", question));
    }

    private void capture(int result, Intent data, String question) {
        try {
            foreground(true);
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(result, data);
            projection.registerCallback(new MediaProjection.Callback() {}, ui);
            DisplayMetrics real = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(real);
            float scale = Math.min(1f, 1600f / Math.max(real.widthPixels, real.heightPixels));
            int w = (int) (real.widthPixels * scale), h = (int) (real.heightPixels * scale);
            ball.setVisibility(View.INVISIBLE);
            reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2);
            screen = projection.createVirtualDisplay("bolinha", w, h, real.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, ui);
            ui.postDelayed(() -> grab(question, w, h, 0), 900);
        } catch (Exception e) {
            endCapture();
            say("Não consegui ver a tela.");
        }
    }

    private void grab(String question, int w, int h, int tries) {
        if (reader == null) return;
        try (Image image = reader.acquireLatestImage()) {
            if (image == null) {
                if (tries < 10) {
                    ui.postDelayed(() -> grab(question, w, h, tries + 1), 200);
                } else {
                    endCapture();
                    say("Não consegui ver a tela.");
                }
                return;
            }
            Image.Plane plane = image.getPlanes()[0];
            Bitmap wide = Bitmap.createBitmap(plane.getRowStride() / plane.getPixelStride(), h,
                    Bitmap.Config.ARGB_8888);
            wide.copyPixelsFromBuffer(plane.getBuffer());
            ByteArrayOutputStream jpg = new ByteArrayOutputStream();
            Bitmap.createBitmap(wide, 0, 0, w, h).compress(Bitmap.CompressFormat.JPEG, 80, jpg);
            endCapture();
            say("Olhando...");
            ask(question, Base64.encodeToString(jpg.toByteArray(), Base64.NO_WRAP));
        } catch (Exception e) {
            endCapture();
            say("Não consegui ver a tela.");
        }
    }

    private void endCapture() {
        if (screen != null) screen.release();
        if (reader != null) reader.close();
        if (projection != null) projection.stop();
        screen = null;
        reader = null;
        projection = null;
        busy = false;
        ball.setVisibility(View.VISIBLE);
        try { foreground(false); } catch (Exception ignored) { }
    }

    private void listen() {
        if (busy || ears != null) return;
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            say("Seu celular não tem reconhecimento de voz ativado.");
            return;
        }
        ears = SpeechRecognizer.createSpeechRecognizer(this);
        ears.setRecognitionListener(new RecognitionListener() {
            @Override public void onResults(Bundle b) {
                ArrayList<String> words = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                stopListening();
                if (words != null && !words.isEmpty()) {
                    say("Você: " + words.get(0));
                    handle(words.get(0));
                }
            }
            @Override public void onError(int error) {
                stopListening();
                say("Não te ouvi (erro " + error + "). Tenta de novo!");
            }
            @Override public void onReadyForSpeech(Bundle b) { }
            @Override public void onBeginningOfSpeech() { }
            @Override public void onRmsChanged(float v) { }
            @Override public void onBufferReceived(byte[] bytes) { }
            @Override public void onEndOfSpeech() { }
            @Override public void onPartialResults(Bundle b) { }
            @Override public void onEvent(int type, Bundle b) { }
        });
        ball.setListening(true);
        ball.jump();
        ears.startListening(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR"));
    }

    private void stopListening() {
        ball.setListening(false);
        if (ears != null) ears.destroy();
        ears = null;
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

        Runnable hold = () -> {
            float[] s = (float[]) ball.getTag();
            if (s != null && s[4] == 0) {
                s[4] = 2;
                listen();
            }
        };
        ball.setOnTouchListener((v, e) -> {
            float[] s = (float[]) v.getTag();
            if (e.getAction() == MotionEvent.ACTION_DOWN) {
                v.setTag(new float[]{e.getRawX(), e.getRawY(), ballPos.x, ballPos.y, 0});
                ui.postDelayed(hold, 500);
            } else if (s != null && e.getAction() == MotionEvent.ACTION_MOVE) {
                float dx = e.getRawX() - s[0], dy = e.getRawY() - s[1];
                if (s[4] == 0 && Math.hypot(dx, dy) > slop) {
                    s[4] = 1;
                    ui.removeCallbacks(hold);
                }
                if (s[4] == 1) {
                    ballPos.x = (int) (s[2] + dx);
                    ballPos.y = (int) (s[3] + dy);
                    wm.updateViewLayout(ball, ballPos);
                }
            } else if (s != null && e.getAction() == MotionEvent.ACTION_UP && s[4] == 0) {
                ball.jump();
                togglePanel();
            }
            if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                ui.removeCallbacks(hold);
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
        bg.setStroke(dp(3), 0xFF111111);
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

        LinearLayout tools = new LinearLayout(this);
        Button talk = new Button(this);
        talk.setText("Falar");
        talk.setOnClickListener(v -> listen());
        Button see = new Button(this);
        see.setText("Ver tela");
        see.setOnClickListener(v -> {
            String q = input.getText().toString().trim();
            input.setText("");
            look(q.isEmpty() ? "O que aparece na minha tela? Me ajuda com isso." : q);
        });
        tools.addView(talk, new LinearLayout.LayoutParams(0, -2, 1));
        tools.addView(see, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(tools);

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
            handle(q);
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

    private void ask(String question, String photo) {
        String key = getSharedPreferences("bolinha", MODE_PRIVATE).getString("key", "");
        if (key.isEmpty()) {
            say("Falta a chave! Abre o app Bolinha, cola a chave e me chama de novo.");
            return;
        }
        busy = true;
        ball.setThinking(true);
        answer.setText(photo == null ? "Hmm, deixa eu pensar..." : "Olhando sua tela...");
        final String past = history.toString();
        new Thread(() -> {
            String reply;
            JSONArray next = null;
            try {
                JSONArray talk = new JSONArray(past);
                JSONArray content = new JSONArray().put(
                        new JSONObject().put("type", "input_text").put("text", question));
                if (photo != null) {
                    content.put(new JSONObject().put("type", "input_image")
                            .put("image_url", "data:image/jpeg;base64," + photo));
                }
                talk.put(new JSONObject().put("role", "user").put("content", content));
                JSONObject body = new JSONObject()
                        .put("model", "gpt-6-luna")
                        .put("instructions", "Você é a Bolinha, um mascote preto de olhos grandes, fofo e divertido. "
                                + "Responda em português, de forma curta, simples e sem formatação. "
                                + "Você só vê a tela quando uma imagem vem junto com o pedido.")
                        .put("reasoning", new JSONObject().put("effort", "low"))
                        .put("store", false)
                        .put("input", talk);
                HttpURLConnection c = (HttpURLConnection) new URL("https://api.openai.com/v1/responses")
                        .openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(90000);
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("Authorization", "Bearer " + key);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
                int code = c.getResponseCode();
                if (code == 200) {
                    JSONArray output = new JSONObject(read(c.getInputStream())).getJSONArray("output");
                    StringBuilder text = new StringBuilder();
                    for (int i = 0; i < output.length(); i++) {
                        JSONArray parts = output.getJSONObject(i).optJSONArray("content");
                        for (int k = 0; parts != null && k < parts.length(); k++) {
                            text.append(parts.getJSONObject(k).optString("text"));
                        }
                    }
                    reply = text.toString().trim();
                    // a foto não fica guardada no histórico, só o texto
                    talk.put(talk.length() - 1, new JSONObject().put("role", "user").put("content", question));
                    talk.put(new JSONObject().put("role", "assistant").put("content", reply));
                    while (talk.length() > 12) talk.remove(0);
                    next = talk;
                } else if (code == 429) {
                    reply = "A OpenAI recusou: sem créditos na conta ou pedidos demais (erro 429).";
                } else if (code == 401) {
                    reply = "A chave não funcionou. Confere se colou ela inteira.";
                } else {
                    reply = "Deu erro " + code + ". Me manda um print pra arrumar!";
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
                say(text);
            });
        }).start();
    }

    private static String read(InputStream in) {
        try (Scanner s = new Scanner(in, "UTF-8")) {
            return s.useDelimiter("\\A").hasNext() ? s.next() : "";
        }
    }

    @Override public void onDestroy() {
        stopListening();
        if (projection != null) projection.stop();
        if (panel.isAttachedToWindow()) wm.removeView(panel);
        if (ball.isAttachedToWindow()) wm.removeView(ball);
        super.onDestroy();
    }
}
