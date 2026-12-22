package id.vmc.engine;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@SuppressWarnings("deprecation")
public final class CameraActivity extends Activity implements TextureView.SurfaceTextureListener {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean();
    private TextureView preview;
    private FrameLayout frame;
    private TextView status;
    private Camera camera;
    private VisionTracker tracker;
    private CornersView picker;
    private boolean sampling;
    private int generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setBackgroundColor(0xff15151c);
        layout.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
            return insets;
        });
        status = new TextView(this);
        status.setPadding(20, 18, 20, 18);
        status.setText("Tampilkan posisi awal. Pegang kamera tetap selama pemindaian.");
        layout.addView(status);
        frame = new FrameLayout(this);
        preview = new TextureView(this);
        frame.addView(preview, new FrameLayout.LayoutParams(-1, -1));
        preview.setSurfaceTextureListener(this);
        layout.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1));
        Button calibrate = new Button(this);
        calibrate.setText("Kalibrasi kamera");
        calibrate.setOnClickListener(view -> calibrate());
        layout.addView(calibrate);
        setContentView(layout);
    }

    private void calibrate() {
        if (camera == null || picker != null) return;
        sampling = false;
        final int session = ++generation;
        picker = new CornersView(this, corners -> {
            int w = preview.getWidth(), h = preview.getHeight();
            for (int i = 0; i < 8; i += 2) {
                corners[i] = corners[i] * 480 / w;
                corners[i+1] = corners[i+1] * 640 / h;
            }
            frame.removeView(picker);
            picker = null;
            status.setText("Menyiapkan Stockfish…");
            worker.execute(() -> {
                if (tracker != null) { Replay.save(this, tracker.moves(), "Kamera"); tracker.close(); }
                tracker = null;
                Stockfish fish = null;
                try {
                    fish = EngineSettings.open(this);
                    tracker = new VisionTracker(fish, corners, getIntent().getBooleanExtra("flipped", false),
                            getIntent().getBooleanExtra("white", true), EngineSettings.thinkTime(this, true), value -> main.post(() -> {
                                if (session == generation) status.setText(value);
                            }));
                    main.post(() -> {
                        if (session == generation) {
                            sampling = true;
                            main.post(tick);
                        }
                    });
                } catch (Exception e) {
                    if (fish != null) fish.close();
                    main.post(() -> { if (session == generation) status.setText(e.getMessage()); });
                }
            });
        });
        frame.addView(picker, new FrameLayout.LayoutParams(-1,-1));
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!sampling) return;
            if (busy.compareAndSet(false, true)) {
                Bitmap bitmap = preview.getBitmap(480, 640);
                int session = generation;
                if (bitmap == null) busy.set(false);
                else worker.execute(() -> {
                    try {
                        if (tracker != null) tracker.frame(bitmap);
                    } catch (Exception e) {
                        main.post(() -> {
                            if (generation == session) {
                                sampling = false;
                                status.setText("Kalibrasi ulang: " + e.getMessage());
                            }
                        });
                    } finally {
                        bitmap.recycle();
                        busy.set(false);
                    }
                });
            }
            main.postDelayed(this, 320);
        }
    };

    private void openCamera(SurfaceTexture surface) {
        if (camera != null) return;
        try {
            camera = Camera.open();
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(0, info);
            camera.setDisplayOrientation(info.orientation);
            Camera.Parameters parameters = camera.getParameters();
            if (parameters.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                parameters.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
                camera.setParameters(parameters);
            }
            camera.setPreviewTexture(surface);
            camera.startPreview();
        } catch (Exception e) {
            releaseCamera();
            status.setText("Kamera gagal dibuka: " + e.getMessage());
        }
    }

    private void releaseCamera() {
        sampling = false;
        generation++;
        main.removeCallbacks(tick);
        if (picker != null) {
            frame.removeView(picker);
            picker = null;
        }
        if (camera != null) {
            camera.release();
            camera = null;
        }
        if (!worker.isShutdown()) worker.execute(() -> {
            if (tracker != null) { Replay.save(this, tracker.moves(), "Kamera"); tracker.close(); }
            tracker = null;
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (preview.isAvailable()) openCamera(preview.getSurfaceTexture());
    }
    @Override protected void onPause() { releaseCamera(); super.onPause(); }
    @Override protected void onDestroy() { worker.shutdown(); super.onDestroy(); }
    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) { openCamera(texture); }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) { }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) { }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { releaseCamera(); return true; }
}
