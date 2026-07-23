package com.example.awakeway;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.example.awakeway.databinding.ActivityMainBinding;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "AwakeWay";
    private static final int CAM_PERM = 101;

    private static final float EAR_THRESHOLD = 0.20f;
    private static final int   DROWSY_FRAMES = 20;

    private ActivityMainBinding binding;
    private ExecutorService cameraExecutor;
    private TextToSpeech tts;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int closedFrames = 0;
    private boolean isAlarming = false;
    private boolean isNightMode = false;
    private boolean ttsReady = false;

    private final Runnable alarmRunnable = new Runnable() {
        @Override
        public void run() {
            if (isAlarming && ttsReady) {
                tts.speak("Wake up! Wake up!", TextToSpeech.QUEUE_FLUSH, null, "alarm");
                handler.postDelayed(this, 2500);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Screen never turns off
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // Text to Speech
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int result = tts.setLanguage(Locale.ENGLISH);
                if (result != TextToSpeech.LANG_MISSING_DATA
                        && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts.setSpeechRate(0.85f);
                    tts.setPitch(1.1f);
                    ttsReady = true;
                }
            }
        });

        binding.stopAlarmBtn.setOnClickListener(v -> stopAlarm());

        // Tap camera or overlay to toggle night mode
        binding.previewView.setOnClickListener(v -> toggleWhiteLight());
        binding.whiteOverlay.setOnClickListener(v -> toggleWhiteLight());

        if (hasCamPermission()) {
            startCamera();
        } else {
            ActivityCompat.requestPermissions(
                    this,
                    new String[]{Manifest.permission.CAMERA},
                    CAM_PERM
            );
        }

        cameraExecutor = Executors.newSingleThreadExecutor();
    }

    private void toggleWhiteLight() {
        // Only toggle if alarm is NOT going off
        if (isAlarming) return;

        WindowManager.LayoutParams params = getWindow().getAttributes();
        if (!isNightMode) {
            // Turn ON night mode
            params.screenBrightness = 1.0f;
            getWindow().setAttributes(params);
            binding.whiteOverlay.setVisibility(View.VISIBLE);
            binding.whiteOverlay.bringToFront();
            // Show hint text on overlay
            binding.statusText.setText("Night Mode ON — Tap to turn off");
            binding.statusText.setBackgroundColor(0xAA000000);
            binding.statusText.bringToFront();
            isNightMode = true;
        } else {
            // Turn OFF night mode
            params.screenBrightness =
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().setAttributes(params);
            binding.whiteOverlay.setVisibility(View.GONE);
            binding.statusText.setText("Awake");
            isNightMode = false;
        }
    }

    private boolean hasCamPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code,
                                           @NonNull String[] perms,
                                           @NonNull int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == CAM_PERM
                && results.length > 0
                && results[0] == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        } else {
            binding.statusText.setText("Camera permission denied");
        }
    }

    private void startCamera() {
        ProcessCameraProvider.getInstance(this).addListener(() -> {
            try {
                ProcessCameraProvider provider =
                        ProcessCameraProvider.getInstance(this).get();

                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(binding.previewView.getSurfaceProvider());

                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(
                                ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build();

                analysis.setAnalyzer(cameraExecutor,
                        new EarAnalyzer((leftEar, rightEar, faceFound) ->
                                runOnUiThread(() ->
                                        handleEar(leftEar, rightEar, faceFound)
                                )
                        )
                );

                provider.unbindAll();
                provider.bindToLifecycle(
                        this,
                        CameraSelector.DEFAULT_FRONT_CAMERA,
                        preview,
                        analysis
                );

            } catch (Exception e) {
                Log.e(TAG, "Camera failed: " + e.getMessage());
            }

        }, ContextCompat.getMainExecutor(this));
    }

    private void handleEar(float leftEar, float rightEar, boolean faceFound) {
        if (!faceFound) {
            if (!isNightMode)
                binding.statusText.setText("No face detected");
            binding.earText.setText("EAR: --");
            closedFrames = 0;
            return;
        }

        float avg = (leftEar + rightEar) / 2f;
        binding.earText.setText(String.format("EAR: %.3f", avg));

        if (avg < EAR_THRESHOLD) {
            closedFrames++;
            // Only update status if NOT in night mode and NOT alarming
            if (!isAlarming && !isNightMode)
                binding.statusText.setText("Eyes closing... (" + closedFrames + ")");

            if (closedFrames >= DROWSY_FRAMES && !isAlarming) {
                triggerAlarm();
            }

        } else {
            // Eyes open
            closedFrames = 0;
            if (isAlarming) {
                stopAlarm();
            }
            // ← night mode is NEVER touched here
        }
    }

    private void triggerAlarm() {
        isAlarming = true;
        // ← night mode is NEVER turned off here either
        binding.statusText.setText("WAKE UP!");
        binding.statusText.setBackgroundColor(0xAAFF0000);
        binding.statusText.bringToFront();
        binding.stopAlarmBtn.setVisibility(View.VISIBLE);
        binding.stopAlarmBtn.bringToFront();
        handler.post(alarmRunnable);
    }

    private void stopAlarm() {
        isAlarming = false;
        closedFrames = 0;
        handler.removeCallbacks(alarmRunnable);
        if (ttsReady) tts.stop();
        binding.stopAlarmBtn.setVisibility(View.GONE);

        // Restore correct status text based on night mode state
        if (isNightMode) {
            binding.statusText.setText("Night Mode ON — Tap to turn off");
            binding.statusText.setBackgroundColor(0xAA000000);
        } else {
            binding.statusText.setText("Awake");
            binding.statusText.setBackgroundColor(0xAA000000);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        handler.removeCallbacks(alarmRunnable);
    }
}