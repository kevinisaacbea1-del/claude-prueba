package com.claudeprueba.linterna;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.media.ThumbnailUtils;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.util.Size;
import android.graphics.Color;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private static final int PICK = 1;

    private SharedPreferences prefs;
    private CameraManager camera;
    private String torchId;
    private boolean on, inVault, picking;
    private final StringBuilder typed = new StringBuilder();
    private VideoView player;
    private MediaController controls;
    private int rotation;
    private final ExecutorService thumbs = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("p", MODE_PRIVATE);
        camera = (CameraManager) getSystemService(CAMERA_SERVICE);
        try {
            for (String id : camera.getCameraIdList()) {
                Boolean flash = camera.getCameraCharacteristics(id)
                        .get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (flash != null && flash) { torchId = id; break; }
            }
        } catch (Exception ignored) { }
        showTorch();
        if (!prefs.contains("hash")) askNewPin();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Al salir de la app se cierra la boveda (excepto mientras se eligen videos)
        if (!picking) {
            setTorch(false);
            showTorch();
        }
    }

    @Override
    public void onBackPressed() {
        if (player != null) showVault();
        else if (inVault) showTorch();
        else super.onBackPressed();
    }

    // ---------- Linterna ----------

    private void showTorch() {
        closePlayer();
        inVault = false;
        typed.setLength(0);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);

        LinearLayout root = column();
        root.setBackgroundColor(Color.BLACK);

        TorchView torch = new TorchView(this, key -> {
            if (!on && typed.length() < 64) typed.append(key);
        });
        torch.setOn(on);
        root.addView(torch, new LinearLayout.LayoutParams(-1, 0, 1));

        ImageButton power = new ImageButton(this);
        paintPower(power);
        power.setSoundEffectsEnabled(false);
        power.setContentDescription("Encender o apagar");
        power.setOnClickListener(v -> {
            if (!on) {
                // PIN correcto: abre la boveda sin prender la luz
                boolean ok = isPin(typed.toString());
                typed.setLength(0);
                if (ok) { showVault(); return; }
                setTorch(true);
            } else {
                typed.setLength(0);
                setTorch(false);
            }
            torch.setOn(on);
            paintPower(power);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(84), dp(84));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, dp(8), 0, dp(28));
        root.addView(power, lp);
        setContentView(root);
    }

    private void paintPower(ImageButton power) {
        power.setBackground(round(on ? Color.WHITE : 0xFF26262B, 42));
        power.setImageResource(R.drawable.power);
        power.setColorFilter(on ? 0xFF2F6BFF : Color.WHITE);
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private void setTorch(boolean value) {
        on = value;
        if (torchId == null) return;
        try {
            camera.setTorchMode(torchId, value);
        } catch (Exception ignored) { }
    }

    // ---------- PIN ----------

    private String hash(String pin) {
        try {
            String salt = prefs.getString("salt", "");
            byte[] data = MessageDigest.getInstance("SHA-256")
                    .digest((salt + pin).getBytes(StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(data, android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean isPin(String pin) {
        return !pin.isEmpty() && hash(pin).equals(prefs.getString("hash", null));
    }

    private void askNewPin() {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Solo numeros");
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Nuevo PIN")
                .setView(input)
                .setCancelable(prefs.contains("hash"))
                .setPositiveButton("Guardar", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String pin = input.getText().toString();
            if (!pin.matches("[0-9]{1,64}")) {
                input.setError("Escribe un PIN");
                return;
            }
            prefs.edit().putString("salt", UUID.randomUUID().toString()).apply();
            prefs.edit().putString("hash", hash(pin)).apply();
            dialog.dismiss();
        });
    }

    // ---------- Boveda ----------

    private File vault() {
        File dir = new File(getFilesDir(), "videos");
        dir.mkdirs();
        return dir;
    }

    private void showVault() {
        closePlayer();
        inVault = true;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        LinearLayout root = column();
        root.setBackgroundColor(Color.BLACK);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(48), dp(16), dp(12));
        TextView title = text("Mis videos", 32);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        TextView add = circle("+");
        add.setOnClickListener(v -> pickVideos());
        bar.addView(add);
        TextView more = circle("\u22ee");
        more.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, more);
            menu.getMenu().add("Cambiar PIN");
            menu.setOnMenuItemClickListener(item -> { askNewPin(); return true; });
            menu.show();
        });
        bar.addView(more);
        root.addView(bar);

        LinearLayout list = column();
        list.setPadding(dp(12), 0, dp(12), dp(24));
        File[] files = vault().listFiles();
        if (files == null || files.length == 0) {
            TextView empty = text("Toca + para guardar videos", 16);
            empty.setTextColor(0xFF9A9AA0);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(120), 0, 0);
            list.addView(empty);
        } else {
            Arrays.sort(files);
            for (File f : files) list.addView(card(f), cardParams());
            TextView hint = text("Deja apretado un video para sacarlo o borrarlo", 13);
            hint.setTextColor(0xFF9A9AA0);
            list.addView(hint);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private TextView circle(String value) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(24);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackground(round(0xFF26262B, 24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(48), dp(48));
        lp.setMarginStart(dp(10));
        t.setLayoutParams(lp);
        return t;
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(10));
        return lp;
    }

    private View card(File f) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(12), dp(12), dp(12));
        row.setBackground(round(0xFF1C1C20, 24));

        ImageView thumb = new ImageView(this);
        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        thumb.setBackground(round(0xFF2E2E34, 14));
        thumb.setClipToOutline(true);
        row.addView(thumb, new LinearLayout.LayoutParams(dp(96), dp(64)));
        thumbs.execute(() -> {
            try {
                Bitmap bitmap = ThumbnailUtils.createVideoThumbnail(f, new Size(dp(96), dp(64)), null);
                runOnUiThread(() -> thumb.setImageBitmap(bitmap));
            } catch (IOException ignored) { }
        });

        LinearLayout info = column();
        TextView name = text(f.getName(), 16);
        name.setPadding(dp(14), 0, 0, 0);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(name);
        TextView size = text(Formatter.formatShortFileSize(this, f.length()), 13);
        size.setPadding(dp(14), dp(2), 0, 0);
        size.setTextColor(0xFF9A9AA0);
        info.addView(size);
        row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));

        row.setOnClickListener(v -> play(f));
        row.setOnLongClickListener(v -> { options(f); return true; });
        return row;
    }

    private void play(File f) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        player = new VideoView(this);
        frame.addView(player, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        TextView back = circle("\u2190");
        back.setBackground(round(0x99000000, 24));
        back.setContentDescription("Volver a la lista");
        back.setOnClickListener(v -> showVault());
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.START);
        lp.setMargins(dp(16), dp(32), 0, 0);
        frame.addView(back, lp);

        TextView rotate = circle("\u27f3");
        rotate.setBackground(round(0x99000000, 24));
        rotate.setContentDescription("Girar pantalla");
        rotate.setOnClickListener(v -> {
            boolean landscape = getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE;
            rotation = landscape ? ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            setRequestedOrientation(rotation);
        });
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        rlp.setMargins(0, dp(32), dp(16), 0);
        frame.addView(rotate, rlp);

        // Los botones aparecen y desaparecen junto con los controles
        controls = new MediaController(this) {
            @Override
            public void show(int timeout) {
                super.show(timeout);
                back.setVisibility(View.VISIBLE);
                rotate.setVisibility(View.VISIBLE);
            }

            @Override
            public void hide() {
                super.hide();
                back.setVisibility(View.GONE);
                rotate.setVisibility(View.GONE);
            }
        };
        controls.setAnchorView(player);
        player.setMediaController(controls);
        player.setOnPreparedListener(mp -> controls.show());
        player.setVideoPath(f.getAbsolutePath());
        setContentView(frame);
        // USER: solo gira solo si el giro automatico del telefono esta activado
        rotation = ActivityInfo.SCREEN_ORIENTATION_USER;
        fullscreen(true);
        player.start();
    }

    private void closePlayer() {
        if (player == null) return;
        controls.hide();
        player.stopPlayback();
        player = null;
        controls = null;
        fullscreen(false);
    }

    private void fullscreen(boolean full) {
        // Solo el reproductor puede girar; el resto de la app queda vertical
        setRequestedOrientation(full ? rotation : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.layoutInDisplayCutoutMode = full
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
        getWindow().setAttributes(params);
        if (full) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(full
                ? View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                : View.SYSTEM_UI_FLAG_VISIBLE);
    }

    @Override
    public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        // Al girar, los controles se vuelven a colocar al tocar la pantalla
        if (controls != null) controls.hide();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && player != null) fullscreen(true);
    }

    private void options(File f) {
        new AlertDialog.Builder(this)
                .setTitle(f.getName())
                .setItems(new String[]{"Sacar a la galeria", "Borrar"}, (d, which) -> {
                    if (which == 0) export(f);
                    else new AlertDialog.Builder(this)
                            .setMessage("Borrar para siempre?")
                            .setPositiveButton("Borrar", (x, y) -> { f.delete(); showVault(); })
                            .setNegativeButton("No", null)
                            .show();
                })
                .show();
    }

    private void pickVideos() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("video/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        picking = true;
        startActivityForResult(intent, PICK);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        picking = false;
        if (request != PICK || result != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        if (data.getClipData() != null) {
            for (int i = 0; i < data.getClipData().getItemCount(); i++)
                uris.add(data.getClipData().getItemAt(i).getUri());
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        toast("Guardando...");
        new Thread(() -> {
            List<Uri> copied = new ArrayList<>();
            for (Uri uri : uris) {
                File target = freeFile(nameOf(uri));
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(target)) {
                    copy(in, out);
                    copied.add(uri);
                } catch (Exception e) {
                    target.delete();
                }
            }
            runOnUiThread(() -> {
                if (inVault) showVault();
                if (copied.size() < uris.size()) toast("Algunos videos no se pudieron guardar");
                if (!copied.isEmpty() && inVault) askDeleteOriginals(copied);
            });
        }).start();
    }

    private void askDeleteOriginals(List<Uri> uris) {
        new AlertDialog.Builder(this)
                .setMessage("Guardados. Borrar los originales del telefono?")
                .setPositiveButton("Borrar", (d, w) -> {
                    int failed = 0;
                    for (Uri uri : uris) {
                        try {
                            if (!DocumentsContract.deleteDocument(getContentResolver(), uri)) failed++;
                        } catch (Exception e) {
                            failed++;
                        }
                    }
                    if (failed > 0) toast("Borra a mano " + failed + " desde la galeria");
                })
                .setNegativeButton("No", null)
                .show();
    }

    private void export(File f) {
        toast("Sacando...");
        new Thread(() -> {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, f.getName());
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH, "Movies");
            Uri uri = null;
            boolean ok = false;
            try {
                uri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
                try (InputStream in = new FileInputStream(f);
                     OutputStream out = getContentResolver().openOutputStream(uri)) {
                    copy(in, out);
                    ok = true;
                }
            } catch (Exception e) {
                if (uri != null) getContentResolver().delete(uri, null, null);
            }
            boolean done = ok;
            runOnUiThread(() -> {
                if (done) f.delete();
                toast(done ? "Listo, esta en Movies" : "No se pudo sacar");
                if (inVault) showVault();
            });
        }).start();
    }

    // ---------- Utilidades ----------

    private String nameOf(Uri uri) {
        try (Cursor c = getContentResolver().query(uri,
                new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null)
                return c.getString(0).replace('/', '_');
        } catch (Exception ignored) { }
        return "video.mp4";
    }

    private File freeFile(String name) {
        File f = new File(vault(), name);
        for (int i = 2; f.exists(); i++) f = new File(vault(), i + "_" + name);
        return f;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        int n;
        while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(String value, int size) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(Color.WHITE);
        t.setPadding(dp(20), dp(14), dp(20), dp(14));
        return t;
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
