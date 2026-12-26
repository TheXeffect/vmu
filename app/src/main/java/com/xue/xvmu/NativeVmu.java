package com.xue.xvmu;

/**
 * JNI bridge to libxvmu.so: the vendored libevmu VMU core plus XD's
 * vmu_link transport. All methods are static; the native side owns
 * the one VMU session and its thread.
 */
public final class NativeVmu {
    static {
        System.loadLibrary("xvmu");
    }

    private NativeVmu() {
    }

    // Link states, mirroring vmu_link.h (XdLinkState).
    public static final int LINK_IDLE = 0;
    public static final int LINK_WAITING = 1;
    public static final int LINK_CONNECTING = 2;
    public static final int LINK_CONNECTED = 3;
    public static final int LINK_DOWN = 4;
    public static final int LINK_ERROR = 5;

    /** Starts the session on the given image path. "" = started;
     * anything else is a plain-language error for the user. */
    public static native String start(String path);

    /** Stops the session (final save first). */
    public static native void stop();

    public static native boolean isActive();

    /** Snapshot + write the image now. False when no session. */
    public static native boolean saveNow();

    /** Button mask bits: 1=Up 2=Down 4=Left 8=Right 16=A 32=B
     * 64=Sleep. Mode is deliberately absent (see xvmu_jni.cpp). */
    public static native void setButtons(int mask);

    /** Copies the latest LCD snapshot (48x32 ARGB) into pixels. */
    public static native boolean copyPixels(int[] pixels);

    /** Heartbeat: published LCD frame count. */
    public static native long frameSeq();

    /** Validates an image without starting a session. Returns its
     * GAME file name ("" when valid but gameless), null when the
     * image is unusable. */
    public static native String inspectImage(String path);

    /** GAME file name of the running session ("" if none). */
    public static native String gameName();

    /** Starts hosting a Wi-Fi link on XD's port. "" = started. */
    public static native String linkHostWifi();

    /** Joins a Wi-Fi link host at the given IP. "" = started. */
    public static native String linkJoinWifi(String ip);

    /** Unplugs any link session. */
    public static native void linkStop();

    public static native int linkState();

    public static native String linkStatus();

    /** Resets the VMU program (the stuck-link escape hatch). */
    public static native void linkReset();
}
