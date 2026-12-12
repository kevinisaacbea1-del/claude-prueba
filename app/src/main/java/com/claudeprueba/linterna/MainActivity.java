package com.claudeprueba.linterna;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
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

public class MainActivity extends Activity {
    private static final int PICK = 1;

    private SharedPreferences prefs;
    private CameraManager camera;
    private String torchId;
    private boolean on, inVault, picking;
    private final StringBuilder typed = new StringBuilder();
    private VideoView player;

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
        inVault = false;
        player = null;
        typed.setLength(0);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);

        LinearLayout root = column();

        // Teclado invisible: 1-9 en cuadricula y el 0 abajo al centro
        String[][] keys = {{"1","2","3"}, {"4","5","6"}, {"7","8","9"}, {"","0",""}};
        for (String[] row : keys) {
            LinearLayout line = new LinearLayout(this);
            for (String key : row) {
                View cell = new View(this);
                cell.setSoundEffectsEnabled(false);
                if (!key.isEmpty()) cell.setOnClickListener(v -> {
                    if (on && typed.length() < 64) typed.append(key);
                });
                line.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            }
            root.addView(line, new LinearLayout.LayoutParams(-1, 0, 1));
        }

        Button power = new Button(this);
        power.setText(on ? "Apagar" : "Encender");
        power.setTextSize(22);
        power.setOnClickListener(v -> {
            if (!on) {
                typed.setLength(0);
                setTorch(true);
                power.setText("Apagar");
            } else {
                boolean ok = isPin(typed.toString());
                typed.setLength(0);
                setTorch(false);
                power.setText("Encender");
                if (ok) showVault();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(80));
        lp.setMargins(dp(40), dp(8), dp(40), dp(32));
        root.addView(power, lp);
        setContentView(root);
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
        inVault = true;
        player = null;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        LinearLayout root = column();
        LinearLayout bar = new LinearLayout(this);
        TextView title = text("Mis videos", 22);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        Button add = new Button(this);
        add.setText("+");
        add.setOnClickListener(v -> pickVideos());
        bar.addView(add, new LinearLayout.LayoutParams(dp(64), -2));
        Button more = new Button(this);
        more.setText("⋮");
        more.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, more);
            menu.getMenu().add("Cambiar PIN");
            menu.setOnMenuItemClickListener(item -> { askNewPin(); return true; });
            menu.show();
        });
        bar.addView(more, new LinearLayout.LayoutParams(dp(64), -2));
        root.addView(bar);

        LinearLayout list = column();
        File[] files = vault().listFiles();
        if (files == null || files.length == 0) {
            list.addView(text("Toca + para guardar videos", 16));
        } else {
            Arrays.sort(files);
            for (File f : files) {
                TextView row = text("▶  " + f.getName(), 18);
                row.setOnClickListener(v -> play(f));
                row.setOnLongClickListener(v -> { options(f); return true; });
                list.addView(row);
            }
            list.addView(text("Deja apretado un video para sacarlo o borrarlo", 13));
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private void play(File f) {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(Color.BLACK);
        player = new VideoView(this);
        frame.addView(player, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        MediaController controls = new MediaController(this);
        controls.setAnchorView(player);
        player.setMediaController(controls);
        player.setVideoPath(f.getAbsolutePath());
        setContentView(frame);
        player.start();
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
