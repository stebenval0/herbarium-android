package com.herbarium.home;

import android.content.Context;
import android.content.pm.PackageManager;

/**
 * What this particular device can do, so Herbarium fits any Android 11 or newer: a phone, a Wi-Fi-only tablet, an
 * e-paper reader with no camera or vibration. Parts the device lacks are left out quietly (no "Calls" step on a tablet
 * that can't call, no torch button without a flash) instead of showing something that can never work.
 */
final class Device {
    private Device() {}

    private static boolean has(Context c, String feature) {
        try { return c.getPackageManager().hasSystemFeature(feature); } catch (Exception e) { return true; }   // unknown: assume it can
    }

    /** It can make and receive phone calls. */
    static boolean calls(Context c) {
        return android.os.Build.VERSION.SDK_INT >= 33 ? has(c, "android.hardware.telephony.calling") : has(c, PackageManager.FEATURE_TELEPHONY);
    }
    /** It can send and receive texts. */
    static boolean texts(Context c) {
        return android.os.Build.VERSION.SDK_INT >= 33 ? has(c, "android.hardware.telephony.messaging") : has(c, PackageManager.FEATURE_TELEPHONY);
    }
    static boolean torch(Context c) { return has(c, PackageManager.FEATURE_CAMERA_FLASH); }
    static boolean bluetooth(Context c) { return has(c, PackageManager.FEATURE_BLUETOOTH); }
    static boolean microphone(Context c) { return has(c, PackageManager.FEATURE_MICROPHONE); }
    static boolean vibrates(Context c) {
        try { android.os.Vibrator v = c.getSystemService(android.os.Vibrator.class); return v != null && v.hasVibrator(); } catch (Exception e) { return false; }
    }
}
