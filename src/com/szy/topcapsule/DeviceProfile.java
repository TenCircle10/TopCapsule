package com.szy.topcapsule;

import android.content.Context;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.WindowManager;

/**
 * 运行环境档案：只描述当前设备，不做任何机型判断。
 * 胶囊的位置与尺寸全部在运行时由状态栏高度、挖孔坐标与屏幕尺寸推导。
 */
public class DeviceProfile {

    public final String modelName;
    public final int sdkLevel;
    public final int screenWdp;
    public final int screenHdp;
    public final int densityDpi;

    public DeviceProfile(Context c) {
        String brand = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.trim();
        String model = Build.MODEL == null ? "Android" : Build.MODEL.trim();
        if (!brand.isEmpty() && !model.toLowerCase().startsWith(brand.toLowerCase())) {
            modelName = brand + " " + model;
        } else {
            modelName = model;
        }
        sdkLevel = Build.VERSION.SDK_INT;

        int wdp = 360, hdp = 640, dpi = 320;
        try {
            WindowManager wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            if (wm != null) {
                DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(dm);
                dpi = dm.densityDpi;
                wdp = Math.round(dm.widthPixels / dm.density);
                hdp = Math.round(dm.heightPixels / dm.density);
            }
        } catch (Throwable ignored) {}
        screenWdp = wdp;
        screenHdp = hdp;
        densityDpi = dpi;
    }
}
