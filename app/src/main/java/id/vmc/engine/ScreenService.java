package id.vmc.engine;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class ScreenService extends Service {
    private final Handler main = new Handler(Looper.getMainLooper());
    private Handler background;
    private HandlerThread worker;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader reader;
    private WindowManager windows;
    private LinearLayout panel;
    private TextView status;
    private BoardView guide;
    private boolean showBoard;
    private boolean hasSuggestion;
    private CornersView picker;
    private VisionTracker tracker;
    private int width, height;
    private boolean active;
    private int sideMode;
    private TextView panelTitle;
    private RectF boardBounds;
    private WindowManager.LayoutParams panelParams;
    private Bitmap cachedFrame;
    private long readingSince;
    private volatile boolean picking;
    private float[] pendingCorners;
    private String boardKey() { return "boardCorners." + width + "x" + height; }
    private volatile int scanGeneration;
    private final Runnable scan = new Runnable() {
        @Override public void run() {
            if (reader == null) return;
            consume(reader);
            background.postDelayed(this, 240);
        }
    };
    private final MediaProjection.Callback projectionCallback = new MediaProjection.Callback() {
        @Override public void onStop() { stopSelf(); }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (active) return START_NOT_STICKY;
        NotificationManager notices = getSystemService(NotificationManager.class);
        notices.createNotificationChannel(new NotificationChannel("vision", "VMC Vision", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ScreenService.class).setAction("stop"),
                PendingIntent.FLAG_IMMUTABLE);
        startForeground(19, new Notification.Builder(this, "vision").setSmallIcon(R.drawable.logo)
                .setContentTitle("VMC Vision aktif").setContentText("Perekaman lokal untuk analisis catur")
                .addAction(new Notification.Action.Builder(null, "Hentikan", stop).build()).setOngoing(true).build());
        try {
            worker = new HandlerThread("vmc-screen");
            worker.start();
            background = new Handler(worker.getLooper());
            windows = getSystemService(WindowManager.class);
            android.util.DisplayMetrics metrics = new android.util.DisplayMetrics();
            windows.getDefaultDisplay().getRealMetrics(metrics);
            width = metrics.widthPixels;
            height = metrics.heightPixels;
            float scale = Math.min(1, 1100f / Math.max(width, height));
            int imageWidth = Math.round(width * scale), imageHeight = Math.round(height * scale);
            Intent permission = intent.getParcelableExtra("permission");
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(Activity.RESULT_OK, permission);
            projection.registerCallback(projectionCallback, main);
            reader = ImageReader.newInstance(imageWidth, imageHeight, PixelFormat.RGBA_8888, 2);
            display = projection.createVirtualDisplay("VMC", imageWidth, imageHeight, metrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, null);
            showPanel();
            active = true;
            startSavedBoard();
            background.post(scan);
        } catch (RuntimeException error) {
            Toast.makeText(this, "Perekaman gagal: " + error.getMessage(), Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private WindowManager.LayoutParams window(int width, int height, int flags) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        return params;
    }

    private void showPanel() {
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12), dp(8), dp(12), dp(6));
        android.graphics.drawable.GradientDrawable background = new android.graphics.drawable.GradientDrawable();
        background.setColor(0xff0e1d31);
        background.setCornerRadius(dp(16));
        background.setStroke(dp(1), 0xff294965);
        panel.setBackground(background);
        TextView title = new TextView(this);
        panelTitle = title;
        title.setText("VMC  ·  WARNA OTOMATIS");
        title.setTextColor(0xff82e8eb);
        title.setTextSize(11);
        title.setPadding(0, dp(4), 0, dp(5));
        panel.addView(title);
        status = new TextView(this);
        status.setTextColor(0xffffffff);
        status.setText("Ketuk Kalibrasi dari posisi awal");
        status.setTextSize(13);
        panel.addView(status, new LinearLayout.LayoutParams(dp(172), -2));
        guide = new BoardView(this, square -> {});
        guide.setVisibility(View.GONE);
        guide.setContentDescription("Diagram langkah yang disarankan");
        LinearLayout.LayoutParams diagram = new LinearLayout.LayoutParams(dp(116), dp(116));
        diagram.gravity = Gravity.CENTER_HORIZONTAL;
        diagram.topMargin = dp(6);
        panel.addView(guide, diagram);
        LinearLayout actions = new LinearLayout(this);
        Button setup = new Button(this);
        setup.setText("Kalibrasi");
        setup.setOnClickListener(view -> calibrate());
        Button stop = new Button(this);
        stop.setText("✕");
        stop.setContentDescription("Hentikan perekaman");
        stop.setOnClickListener(view -> stopSelf());
        Button side = new Button(this);
        side.setText("Auto");
        side.setContentDescription("Ganti warna bantuan");
        side.setOnClickListener(view -> {
            sideMode = (sideMode + 1) % 3;
            side.setText(new String[]{"Auto", "Putih", "Hitam"}[sideMode]);
            panelTitle.setText("VMC  ·  " + side.getText());
            hasSuggestion = false;
            updateGuide();
            status.setText("Ketuk Kalibrasi untuk menerapkan warna.");
            scanGeneration++;
            this.background.post(this::closeTracker);
        });
        styleControl(setup, true);
        styleControl(side, false);
        styleControl(stop, false);
        actions.addView(setup);
        actions.addView(side);
        Button boardToggle = new Button(this);
        boardToggle.setText("Papan");
        boardToggle.setContentDescription("Tampilkan atau sembunyikan papan mini");
        styleControl(boardToggle, false);
        boardToggle.setOnClickListener(view -> {
            showBoard = !showBoard;
            boardToggle.setSelected(showBoard);
            boardToggle.setText(showBoard ? "Tutup" : "Papan");
            updateGuide();
        });
        actions.addView(boardToggle);
        actions.addView(stop);
        panel.addView(actions);
        Button myTurn = new Button(this);
        myTurn.setText("Giliran saya · cek langkah");
        styleControl(myTurn, true);
        LinearLayout.LayoutParams turnSize = new LinearLayout.LayoutParams(-1, dp(40));
        turnSize.topMargin = dp(4);
        myTurn.setLayoutParams(turnSize);
        myTurn.setOnClickListener(view -> {
            if (picking) return;
            int generation = scanGeneration;
            message("Memeriksa giliran…", generation);
            this.background.post(() -> {
                if (generation != scanGeneration || picking) return;
                if (tracker == null) {
                    message("Papan belum aktif. Ketuk Kalibrasi untuk mulai.", generation);
                    return;
                }
                tracker.requestTurnCheck();
                consume(reader);
            });
        });
        panel.addView(myTurn);
        WindowManager.LayoutParams params = window(-2, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        panelParams = params;
        panel.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                keepPanelOutsideBoard());
        params.x = 12;
        params.y = 85;
        title.setOnTouchListener(new View.OnTouchListener() {
            float x, y;
            int startX, startY;
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getAction() == MotionEvent.ACTION_DOWN) {
                    x = event.getRawX(); y = event.getRawY();
                    startX = params.x; startY = params.y;
                } else if (event.getAction() == MotionEvent.ACTION_MOVE) {
                    params.x = Math.max(0, Math.min(width-panel.getWidth(), startX + (int)(event.getRawX()-x)));
                    params.y = Math.max(0, Math.min(height-panel.getHeight(), startY + (int)(event.getRawY()-y)));
                    windows.updateViewLayout(panel, params);
                }
                return true;
            }
        });
        windows.addView(panel, params);
    }

    private void styleControl(Button button, boolean primary) {
        button.setAllCaps(false);
        button.setTextSize(11);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(6), 0, dp(6), 0);
        button.setTextColor(primary ? 0xff092621 : 0xffe4eef9);
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        surface.setColor(primary ? 0xff7debd6 : 0xff1c314a);
        surface.setCornerRadius(dp(9));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x4466b7a8), surface, null));
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, dp(44));
        size.setMarginEnd(dp(4));
        button.setLayoutParams(size);
    }

    private void calibrate() {
        if (picker != null) return;
        status.setText("Tandai ulang sudut papan");
        picking = true;
        hasSuggestion = false;
        updateGuide();
        panel.setVisibility(View.INVISIBLE);
        picker = new CornersView(this, corners -> {
            int[] origin = new int[2];
            picker.getLocationOnScreen(origin);
            RectF bounds = new RectF(corners[0] + origin[0], corners[1] + origin[1],
                    corners[0] + origin[0], corners[1] + origin[1]);
            for (int i = 2; i < 8; i += 2) bounds.union(corners[i] + origin[0], corners[i+1] + origin[1]);
            boardBounds = bounds;
            for (int i = 0; i < 8; i += 2) {
                corners[i] = (corners[i] + origin[0]) * reader.getWidth() / width;
                corners[i+1] = (corners[i+1] + origin[1]) * reader.getHeight() / height;
            }
            windows.removeView(picker);
            picker = null;
            panel.setVisibility(View.VISIBLE);
            status.setText("Membaca papan…");
            panel.post(this::keepPanelOutsideBoard);
            startBoard(corners);
        });
        windows.addView(picker, window(-1, -1, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN));
    }

    private void startSavedBoard() {
        String stored = EngineSettings.prefs(this).getString(boardKey(), "");
        String[] parts = stored.split(",");
        if (parts.length != 8) return;
        float[] corners = new float[8];
        try {
            for (int i = 0; i < 8; i++) {
                corners[i] = Float.parseFloat(parts[i]);
                if (!Float.isFinite(corners[i])) return;
            }
        } catch (NumberFormatException ignored) { return; }
        RectF bounds = new RectF();
        for (int i = 0; i < 8; i += 2) {
            float x = corners[i] * width / reader.getWidth();
            float y = corners[i+1] * height / reader.getHeight();
            if (i == 0) bounds.set(x, y, x, y);
            else bounds.union(x, y);
        }
        boardBounds = bounds;
        status.setText("Mencari papan tersimpan…");
        startBoard(corners);
    }

    private void saveCorners(float[] corners) {
        StringBuilder value = new StringBuilder();
        for (float coordinate : corners) {
            if (value.length() > 0) value.append(',');
            value.append(coordinate);
        }
        EngineSettings.prefs(this).edit().putString(boardKey(), value.toString()).apply();
    }

    private void startBoard(float[] corners) {
        picking = true;
        final int oldGeneration = scanGeneration;
        final int chosen = sideMode;
        background.postDelayed(() -> {
            if (oldGeneration != scanGeneration) { picking = false; return; }
            picking = false;
            readingSince = SystemClock.elapsedRealtime();
            if (cachedFrame != null) { cachedFrame.recycle(); cachedFrame = null; }
            if (tracker != null && tracker.hasPosition()) {
                try {
                    tracker.reframe(corners);
                    pendingCorners = corners;
                } catch (IllegalArgumentException error) {
                    message(error.getMessage(), scanGeneration);
                }
                return;
            }
            closeTracker();
            final int generation = ++scanGeneration;
            pendingCorners = corners;
                Stockfish fish = null;
                try {
                    fish = EngineSettings.open(this);
                    if (generation != scanGeneration) { fish.close(); return; }
                    readingSince = SystemClock.elapsedRealtime();
                    if (cachedFrame != null) { cachedFrame.recycle(); cachedFrame = null; }
                    tracker = new VisionTracker(fish, corners, chosen == 2, chosen != 2, chosen == 0, EngineSettings.thinkTime(this, true), new VisionTracker.Listener() {
                        @Override public void show(String text) { message(text, generation); }
                        @Override public void calibrated(boolean blackBelow) {
                            main.post(() -> {
                                if (status == null || picker != null || generation != scanGeneration) return;
                                guide.setFlipped(blackBelow);
                                panelTitle.setText("VMC  ·  " + (blackBelow ? "ANDA HITAM" : "ANDA PUTIH"));
                            });
                        }
                        @Override public void move(String text, Position position, String recommendation) {
                            main.post(() -> {
                                if (status == null || picker != null || generation != scanGeneration) return;
                                status.setText(text);
                                guide.state(position, -1, recommendation);
                                hasSuggestion = true;
                                updateGuide();
                            });
                        }
                    });
                } catch (Exception e) {
                    if (fish != null) fish.close();
                    message("Kalibrasi gagal: " + e.getMessage(), generation);
                }
        }, 380);
    }

    private void keepPanelOutsideBoard() {
        if (boardBounds == null || !panel.isAttachedToWindow() || panel.getWidth() == 0) return;
        int[] origin = new int[2];
        panel.getLocationOnScreen(origin);
        int w = panel.getWidth(), h = panel.getHeight(), gap = dp(8);
        if (!RectF.intersects(boardBounds, new RectF(origin[0], origin[1], origin[0]+w, origin[1]+h))) return;
        int above = Math.round(boardBounds.top) - h - gap;
        int below = Math.round(boardBounds.bottom) + gap;
        int offset = origin[1] - panelParams.y;
        int target = above >= offset ? above : below;
        if (target + h > height - dp(24) || target - offset == panelParams.y) return;
        panelParams.y = target - offset;
        windows.updateViewLayout(panel, panelParams);
    }

    private void consume(ImageReader source) {
        if (picking) return;
        Bitmap bitmap = null;
        try (Image frame = source.acquireLatestImage()) {
            if (frame != null && tracker != null && !picking) {
                Image.Plane plane = frame.getPlanes()[0];
                int width = frame.getWidth(), height = frame.getHeight();
                bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                java.nio.ByteBuffer sourcePixels = plane.getBuffer();
                if (plane.getRowStride() == width * 4) {
                    bitmap.copyPixelsFromBuffer(sourcePixels);
                } else {
                    java.nio.ByteBuffer packed = java.nio.ByteBuffer.allocate(width * height * 4);
                    for (int y = 0; y < height; y++) {
                        int begin = y * plane.getRowStride();
                        sourcePixels.limit(begin + width * 4);
                        sourcePixels.position(begin);
                        packed.put(sourcePixels);
                    }
                    packed.rewind();
                    bitmap.copyPixelsFromBuffer(packed);
                }
                if (cachedFrame != null) cachedFrame.recycle();
                cachedFrame = bitmap;
                bitmap = null;
            }
        } catch (RuntimeException failure) {
            if (bitmap != null) bitmap.recycle();
            if (tracker != null) {
                closeTracker();
                message("Gagal membaca layar. Tutup panel lalu aktifkan Layar kembali.", scanGeneration);
            }
        }
        if (tracker == null || picking) return;
        if (cachedFrame == null) {
            if (SystemClock.elapsedRealtime() - readingSince > 3500) {
                closeTracker();
                message("Belum ada gambar layar. Ketuk Kalibrasi untuk mencoba lagi.", scanGeneration);
            }
            return;
        }
        try {
            tracker.frame(cachedFrame);
            if (pendingCorners != null && tracker.isSynchronized()) {
                saveCorners(pendingCorners);
                pendingCorners = null;
            }
        } catch (Exception e) {
            closeTracker();
            message("Analisis terhenti: " + e.getMessage(), scanGeneration);
        }
    }

    private int dp(int value) { return Math.round(getResources().getDisplayMetrics().density * value); }

    private void message(String text, int generation) {
        main.post(() -> {
            if (status == null || picker != null || generation != scanGeneration) return;
            if (!text.contentEquals(status.getText())) status.setText(text);
            hasSuggestion = false;
            updateGuide();
        });
    }

    private void updateGuide() {
        int visibility = showBoard && hasSuggestion ? View.VISIBLE : View.GONE;
        if (guide.getVisibility() != visibility) guide.setVisibility(visibility);
    }

    private void closeTracker() {
        pendingCorners = null;
        if (cachedFrame != null) { cachedFrame.recycle(); cachedFrame = null; }
        if (tracker != null) { Replay.save(this, tracker.moves(), "Layar"); tracker.close(); }
        tracker = null;
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration configuration) {
        super.onConfigurationChanged(configuration);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (picker != null && picker.isAttachedToWindow()) windows.removeView(picker);
        if (panel != null && panel.isAttachedToWindow()) windows.removeView(panel);
        if (display != null) display.release();
        if (projection != null) {
            projection.unregisterCallback(projectionCallback);
            projection.stop();
        }
        if (background != null) {
            background.removeCallbacksAndMessages(null);
            background.post(() -> {
                if (reader != null) reader.close();
                closeTracker();
                worker.quitSafely();
            });
        }
        status = null;
        super.onDestroy();
    }
}
