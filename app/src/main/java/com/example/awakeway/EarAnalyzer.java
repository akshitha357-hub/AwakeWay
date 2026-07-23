package com.example.awakeway;

import androidx.annotation.NonNull;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.facemesh.FaceMesh;
import com.google.mlkit.vision.facemesh.FaceMeshDetection;
import com.google.mlkit.vision.facemesh.FaceMeshDetector;
import com.google.mlkit.vision.facemesh.FaceMeshDetectorOptions;
import com.google.mlkit.vision.facemesh.FaceMeshPoint;

import java.util.List;

public class EarAnalyzer implements ImageAnalysis.Analyzer {

    // MediaPipe face mesh eye landmark indices
    private static final int[] LEFT_EYE  = {362, 385, 387, 263, 373, 380};
    private static final int[] RIGHT_EYE = {33,  160, 158, 133, 153, 144};

    public interface EarCallback {
        void onResult(float leftEar, float rightEar, boolean faceFound);
    }

    private final FaceMeshDetector detector;
    private final EarCallback callback;

    public EarAnalyzer(EarCallback callback) {
        this.callback = callback;
        FaceMeshDetectorOptions options = new FaceMeshDetectorOptions.Builder()
                .setUseCase(FaceMeshDetectorOptions.FACE_MESH)
                .build();
        detector = FaceMeshDetection.getClient(options);
    }

    @Override
    @androidx.camera.core.ExperimentalGetImage
    public void analyze(@NonNull ImageProxy imageProxy) {
        if (imageProxy.getImage() == null) {
            imageProxy.close();
            return;
        }

        InputImage image = InputImage.fromMediaImage(
                imageProxy.getImage(),
                imageProxy.getImageInfo().getRotationDegrees()
        );

        detector.process(image)
                .addOnSuccessListener(faceMeshes -> {
                    if (faceMeshes.isEmpty()) {
                        callback.onResult(0f, 0f, false);
                    } else {
                        FaceMesh face = faceMeshes.get(0);
                        List<FaceMeshPoint> points = face.getAllPoints();
                        float left  = computeEAR(points, LEFT_EYE);
                        float right = computeEAR(points, RIGHT_EYE);
                        callback.onResult(left, right, true);
                    }
                })
                .addOnFailureListener(e -> callback.onResult(0f, 0f, false))
                .addOnCompleteListener(task -> imageProxy.close());
    }

    private float computeEAR(List<FaceMeshPoint> points, int[] idx) {
        float p1x = points.get(idx[0]).getPosition().getX();
        float p1y = points.get(idx[0]).getPosition().getY();
        float p2x = points.get(idx[1]).getPosition().getX();
        float p2y = points.get(idx[1]).getPosition().getY();
        float p3x = points.get(idx[2]).getPosition().getX();
        float p3y = points.get(idx[2]).getPosition().getY();
        float p4x = points.get(idx[3]).getPosition().getX();
        float p4y = points.get(idx[3]).getPosition().getY();
        float p5x = points.get(idx[4]).getPosition().getX();
        float p5y = points.get(idx[4]).getPosition().getY();
        float p6x = points.get(idx[5]).getPosition().getX();
        float p6y = points.get(idx[5]).getPosition().getY();

        float v1 = dist(p2x, p2y, p6x, p6y);
        float v2 = dist(p3x, p3y, p5x, p5y);
        float h  = dist(p1x, p1y, p4x, p4y);

        if (h == 0) return 0f;
        return (v1 + v2) / (2.0f * h);
    }

    private float dist(float x1, float y1, float x2, float y2) {
        float dx = x1 - x2;
        float dy = y1 - y2;
        return (float) Math.sqrt(dx * dx + dy * dy);
    }
}