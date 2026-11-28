package dev.t1m3.qplayer.bridge;

/**
 * Guards the controller's queue, selection, playback intent and published state.
 * The controller's owner thread and host-side readers (UI snapshots, media
 * sessions) hold this monitor around every access to that state.
 */
public final class ControllerLock {

    public static final Object MONITOR = new Object();

    private ControllerLock() {}
}
