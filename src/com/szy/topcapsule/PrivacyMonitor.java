package com.szy.topcapsule;

import android.content.Context;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 隐私使用监测（相机 / 麦克风）。
 *
 * 系统隐私指示灯的完整 API 不对第三方开放，这里用两条公开通道逼近：
 *  - 麦克风：AudioManager.registerAudioRecordingCallback，能拿到使用中的应用包名
 *  - 相机：CameraManager.registerAvailabilityCallback，只能知道「有相机在使用」，拿不到包名
 * 位置没有公开 API，不做伪装。无任何权限要求。
 */
public final class PrivacyMonitor {

    private static volatile boolean micOn = false;
    private static volatile boolean cameraOn = false;
    private static volatile List<String> micPkgs = new ArrayList<>();
    private static AudioManager am = null;
    private static CameraManager cm = null;
    private static final Set<String> busyCameras = new HashSet<>();

    private PrivacyMonitor() {}

    public static synchronized void start(Context c) {
        if (am != null) return;
        Context app = c.getApplicationContext();
        try {
            am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                am.registerAudioRecordingCallback(new AudioManager.AudioRecordingCallback() {
                    @Override
                    public void onRecordingConfigChanged(List<AudioRecordingConfiguration> configs) {
                        try {
                            List<String> pkgs = new ArrayList<>();
                            for (AudioRecordingConfiguration cf : configs) {
                                String pkg = null;
                                try {
                                    pkg = (String) cf.getClass().getMethod("getClientPackageName").invoke(cf);
                                } catch (Throwable ignored) {}
                                boolean active = true;
                                try {
                                    active = (Boolean) cf.getClass().getMethod("isActive").invoke(cf);
                                } catch (Throwable ignored) {}
                                if (active && pkg != null && !pkgs.contains(pkg)) pkgs.add(pkg);
                            }
                            micPkgs = pkgs;
                            micOn = !pkgs.isEmpty();
                        } catch (Throwable ignored) {}
                    }
                }, null);
            }
        } catch (Throwable ignored) {}
        try {
            cm = (CameraManager) app.getSystemService(Context.CAMERA_SERVICE);
            if (cm != null) {
                cm.registerAvailabilityCallback(new CameraManager.AvailabilityCallback() {
                    @Override public void onCameraAvailable(String id) {
                        synchronized (busyCameras) {
                            busyCameras.remove(id);
                            cameraOn = !busyCameras.isEmpty();
                        }
                    }
                    @Override public void onCameraUnavailable(String id) {
                        synchronized (busyCameras) {
                            busyCameras.add(id);
                            cameraOn = true;
                        }
                    }
                }, null);
            }
        } catch (Throwable ignored) {}
    }

    public static boolean micActive() { return micOn; }
    public static boolean cameraActive() { return cameraOn; }
    public static List<String> micPackages() { return micPkgs; }
}
