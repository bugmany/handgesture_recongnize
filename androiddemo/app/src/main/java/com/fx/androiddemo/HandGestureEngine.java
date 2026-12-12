package com.fx.androiddemo;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * JNI wrapper around the MediaPipe Tasks hand landmarker engine
 * (libhand_gesture_jni.so, built from test/hand_landmarker).
 */
public final class HandGestureEngine implements AutoCloseable {
    private static final String TAG = "HandGestureEngine";

    static {
        System.loadLibrary("opencv_java4");
        System.loadLibrary("hand_gesture_jni");
    }

    /** Result for one detected hand. */
    public static final class Hand {
        /** "LEFT" / "RIGHT" / "-" (the person's true hand). */
        public String side;
        /** "ROCK", "PAPER", "SCISSORS", "OK", "WONDERFUL", "666", "SPREAD" or "NONE". */
        public String gesture;
        /** "UP", "DOWN", "LEFT", "RIGHT" or "-" (no significant motion). */
        public String motion;
        /** Number of extended fingers (0..5). */
        public int fingerCount;
        /** 21 landmarks * (x, y, z), normalized to the upright image. */
        public float[] landmarks;

        /** "left hand" / "right hand" / lowercase raw side when unknown. */
        public String handLabel() {
            if ("LEFT".equals(side)) {
                return "left hand";
            }
            if ("RIGHT".equals(side)) {
                return "right hand";
            }
            return side.toLowerCase(Locale.ROOT);
        }

        public String gestureLabel() {
            return gesture.toLowerCase(Locale.ROOT);
        }

        public String motionLabel() {
            return "-".equals(motion) ? "-" : motion.toLowerCase(Locale.ROOT);
        }
    }

    private long handle;

    public HandGestureEngine(String modelPath) {
        handle = nativeCreate(modelPath, 2, 0.5f, 0.5f, 0.5f);
        if (handle == 0) {
            throw new IllegalStateException("Failed to create hand landmarker: " + modelPath);
        }
    }

    /**
     * Runs one VIDEO-mode frame. Planes come straight from
     * ImageProxy.PlaneProxy; rotationDegrees from ImageInfo. Returns an empty
     * list when nothing is detected or on error.
     */
    public List<Hand> detect(ByteBuffer y, ByteBuffer u, ByteBuffer v,
                             int width, int height,
                             int yRowStride, int yPixelStride,
                             int uvRowStride, int uvPixelStride,
                             int rotationDegrees, boolean mirror, long timestampMs) {
        List<Hand> result = new ArrayList<>();
        if (handle == 0) {
            return result;
        }
        String json = nativeDetect(handle, y, u, v, width, height,
                yRowStride, yPixelStride, uvRowStride, uvPixelStride,
                rotationDegrees, mirror, timestampMs);
        try {
            JSONObject root = new JSONObject(json);
            if (!root.optBoolean("ok")) {
                Log.w(TAG, "detect failed: " + root.optString("error"));
                return result;
            }
            JSONArray hands = root.getJSONArray("hands");
            for (int i = 0; i < hands.length(); i++) {
                JSONObject item = hands.getJSONObject(i);
                Hand hand = new Hand();
                hand.side = item.getString("side");
                hand.fingerCount = item.getInt("fingers");
                hand.gesture = item.getString("gesture");
                hand.motion = item.getString("motion");
                JSONArray lm = item.getJSONArray("landmarks");
                hand.landmarks = new float[lm.length()];
                for (int k = 0; k < lm.length(); k++) {
                    hand.landmarks[k] = (float) lm.getDouble(k);
                }
                result.add(hand);
            }
        } catch (JSONException e) {
            Log.w(TAG, "bad engine JSON: " + json, e);
        }
        return result;
    }

    @Override
    public void close() {
        if (handle != 0) {
            nativeClose(handle);
            handle = 0;
        }
    }

    private static native long nativeCreate(String modelPath, int numHands,
                                            float minDetectionConfidence,
                                            float minPresenceConfidence,
                                            float minTrackingConfidence);

    private static native String nativeDetect(long handle,
                                              ByteBuffer y, ByteBuffer u, ByteBuffer v,
                                              int width, int height,
                                              int yRowStride, int yPixelStride,
                                              int uvRowStride, int uvPixelStride,
                                              int rotationDegrees, boolean mirror,
                                              long timestampMs);

    private static native void nativeClose(long handle);
}
