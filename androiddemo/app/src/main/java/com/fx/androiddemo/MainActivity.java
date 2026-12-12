package com.fx.androiddemo;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import android.util.Size;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.android.material.tabs.TabLayout;


import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";

    // {@link SurfaceView} that displays the camera-preview frames processed by a MediaPipe graph.
    private SurfaceView previewDisplayView;

    private static TextView showText;
    private GestureDetector tapGestureDetector;
    private final Object effectSelectionLock = new Object();
    private int selectedEffectId;
    private static long runTime = 0;
    private TabLayout modeTabs = null;

    private static final String[] MODE_TITLES = {
            "手部"
    };

    // Hand landmarker demo (Tasks C++ engine ported from test/hand_landmarker).
    private static final String HAND_MODEL_ASSET = "hand_gesture.task";
    private static final int REQUEST_HAND_CAMERA = 100;
    private HandGestureEngine gestureEngine = null;
    private PreviewView taskPreviewView = null;
    private HandOverlayView handOverlayView = null;
    private ExecutorService analysisExecutor = null;
    private ProcessCameraProvider cameraProvider = null;
    private boolean handMarkActive = false;
    private String lastHandStatus = "";

    @SuppressLint("HandlerLeak")
    static Handler textHandle = new Handler() {
        @Override
        public void handleMessage(@NonNull Message msg) {
            super.handleMessage(msg);
            if (msg.what == 1) {
                //update ui
                Bundle bundle = msg.getData();
                String s = bundle.getString("msg");
                showText.setText(s);
            }
        }
    };
	
	class MyThread extends Thread{
        @Override
        public void run(){
            while (true) {
                long tt = (System.currentTimeMillis() - runTime)/1000;
                try {
                    Thread.sleep(500);
                } catch (Exception e) {

                }
            }
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        showText = (TextView)findViewById(R.id.showText);
        showText.setTextColor(Color.RED);

        setupModeTabs();

        //测试运行时间，正常运行时禁用
        runTime = System.currentTimeMillis();
        new MyThread().start();

        //设置屏幕常亮
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // We use the tap gesture detector to switch between face effects. This allows users to try
        // multiple pre-bundled face effects without a need to recompile the app.
    }

    private void setupModeTabs() {
        modeTabs = findViewById(R.id.mode_tabs);
        for (String title : MODE_TITLES) {
            modeTabs.addTab(modeTabs.newTab().setText(title));
        }
        modeTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                runMode(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                runMode(tab.getPosition());
            }
        });
    }

    private void runMode(int index) {
        switch (index) {
            case 0:
                onHandLandmark(null);
                break;
            default:
                break;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        //SDK恢复
        if(handMarkActive) {
            startHandLandmarkCamera();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        //SDK暂停
        if(handMarkActive) {
            stopHandLandmarkCamera();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        //关闭摄像头
        stopHandLandmarkCamera();
        teardownHandLandmarkViews();
        if(analysisExecutor != null) {
            analysisExecutor.shutdown();
            analysisExecutor = null;
        }
        if(gestureEngine != null) {
            gestureEngine.close();
            gestureEngine = null;
        }
        cameraProvider = null;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if(requestCode == REQUEST_HAND_CAMERA) {
            if(grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startHandLandmarkCamera();
            } else {
                postHandStatus("相机权限被拒绝");
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
//        return super.onTouchEvent(event);
        return tapGestureDetector.onTouchEvent(event);
    }

    public void initPreview() {
        //获取View
        previewDisplayView = new SurfaceView(this);
        ViewGroup viewGroup = findViewById(R.id.preview_display_layout);
        viewGroup.addView(previewDisplayView);
    }

    // ---- Hand landmarker (Tasks C++ engine ported from test/hand_landmarker) ----

    public void onHandLandmark(View v) {
        onClose();
        showText.setText("");
        textHandle.removeMessages(1);

        setupHandLandmarkViews();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQUEST_HAND_CAMERA);
            }
            return;
        }
        startHandLandmarkCamera();
    }

    private void setupHandLandmarkViews() {
        FrameLayout layout = findViewById(R.id.preview_display_layout);
        taskPreviewView = new PreviewView(this);
        layout.addView(taskPreviewView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        handOverlayView = new HandOverlayView(this);
        layout.addView(handOverlayView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        handMarkActive = true;
        lastHandStatus = "";
    }

    private void startHandLandmarkCamera() {
        try {
            String modelPath = ensureHandModelFile();
            if (gestureEngine == null) {
                gestureEngine = new HandGestureEngine(modelPath);
            }
        } catch (Throwable t) {
            Log.e(TAG, "hand landmarker init failed", t);
            postHandStatus("引擎初始化失败: " + t.getMessage());
            return;
        }
        if (analysisExecutor == null) {
            analysisExecutor = Executors.newSingleThreadExecutor();
        }
        final ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                cameraProvider = future.get();
            } catch (Exception e) {
                Log.e(TAG, "camera provider failed", e);
                postHandStatus("相机服务不可用: " + e.getMessage());
                return;
            }
            if (handMarkActive) {
                bindHandLandmarkUseCases();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    private void bindHandLandmarkUseCases() {
        if (taskPreviewView == null || cameraProvider == null) {
            return;
        }
        Preview preview = new Preview.Builder().build();
        preview.setSurfaceProvider(taskPreviewView.getSurfaceProvider());
        ImageAnalysis analysis = new ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setTargetResolution(new Size(640, 480))
                .build();
        analysis.setAnalyzer(analysisExecutor, this::analyzeHandFrame);
        try {
            cameraProvider.unbindAll();
            cameraProvider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis);
        } catch (Exception e) {
            Log.e(TAG, "bind camera failed", e);
            postHandStatus("相机启动失败: " + e.getMessage());
        }
    }

    private void analyzeHandFrame(ImageProxy image) {
        try {
            HandGestureEngine engine = gestureEngine;
            if (engine == null) {
                return;
            }
            ImageProxy.PlaneProxy[] planes = image.getPlanes();
            int rotation = image.getImageInfo().getRotationDegrees();
            List<HandGestureEngine.Hand> hands = engine.detect(
                    planes[0].getBuffer(), planes[1].getBuffer(), planes[2].getBuffer(),
                    image.getWidth(), image.getHeight(),
                    planes[0].getRowStride(), planes[0].getPixelStride(),
                    planes[1].getRowStride(), planes[1].getPixelStride(),
                    rotation, true, SystemClock.uptimeMillis());
            final List<HandGestureEngine.Hand> results = hands;
            final int frameWidth = (rotation == 90 || rotation == 270)
                    ? image.getHeight() : image.getWidth();
            final int frameHeight = (rotation == 90 || rotation == 270)
                    ? image.getWidth() : image.getHeight();
            final String status = buildHandStatus(results);
            runOnUiThread(() -> {
                if (handOverlayView != null) {
                    handOverlayView.setResults(results, frameWidth, frameHeight);
                }
                if (!status.equals(lastHandStatus)) {
                    lastHandStatus = status;
                    showText.setText(status);
                }
            });
        } finally {
            image.close();
        }
    }

    private String ensureHandModelFile() throws IOException {
        File modelFile = new File(getFilesDir(), HAND_MODEL_ASSET);
        long assetSize;
        try (InputStream probe = getAssets().open(HAND_MODEL_ASSET)) {
            assetSize = probe.available();
        }
        if (!modelFile.exists() || modelFile.length() != assetSize) {
            try (InputStream in = getAssets().open(HAND_MODEL_ASSET);
                 OutputStream out = new FileOutputStream(modelFile)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                }
            }
        }
        return modelFile.getAbsolutePath();
    }

    private static String buildHandStatus(List<HandGestureEngine.Hand> hands) {
        if (hands.isEmpty()) {
            return "未检测到手";
        }
        StringBuilder handLine = new StringBuilder("hand:");
        StringBuilder fingersLine = new StringBuilder("fingers:");
        StringBuilder gestureLine = new StringBuilder("gesture:");
        StringBuilder moveLine = new StringBuilder("move:");
        for (HandGestureEngine.Hand hand : hands) {
            String sep = handLine.indexOf(" ") < 0 ? " " : ", ";
            handLine.append(sep).append(hand.handLabel());
            fingersLine.append(sep).append(hand.fingerCount);
            gestureLine.append(sep).append(hand.gestureLabel());
            moveLine.append(sep).append(hand.motionLabel());
        }
        return handLine + "\n" + fingersLine + "\n" + gestureLine + "\n" + moveLine;
    }

    private void postHandStatus(String text) {
        runOnUiThread(() -> {
            lastHandStatus = text;
            showText.setText(text);
        });
    }

    private void stopHandLandmarkCamera() {
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
    }

    private void teardownHandLandmarkViews() {
        FrameLayout layout = findViewById(R.id.preview_display_layout);
        if (handOverlayView != null) {
            layout.removeView(handOverlayView);
            handOverlayView = null;
        }
        if (taskPreviewView != null) {
            layout.removeView(taskPreviewView);
            taskPreviewView = null;
        }
        handMarkActive = false;
    }

    private void onClose() {
        stopHandLandmarkCamera();
        teardownHandLandmarkViews();
    }

}