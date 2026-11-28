package dev.t1m3.qplayer.desktop.media;

/**
 * What the OS media integrations need from the app beyond the
 * {@link dev.t1m3.qplayer.bridge.PlayerController}: somewhere to run a command
 * off the native callback thread, the main window, and quitting.
 */
public interface DesktopMediaHost {

    /**
     * Runs {@code task} on the host's command thread, so a native callback (GDBus,
     * WinRT, AppKit) returns at once. Tasks run in submission order.
     */
    void post(Runnable task);

    /** Shows the main window and brings it to the front (MPRIS {@code Raise}). */
    void restore();

    /** Quits the app through its normal shutdown path (MPRIS {@code Quit}). */
    void quit();

    /** The main window's native handle (the HWND on Windows), or 0 while there is none. */
    long nativeWindowHandle();
}
