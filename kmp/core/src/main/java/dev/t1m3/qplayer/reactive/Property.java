package dev.t1m3.qplayer.reactive;

/**
 * A published controller or settings value. The owner writes it under the
 * controller lock; UI snapshots and other threads read it without locking, so
 * the value is volatile.
 */
public final class Property<T> {

    private volatile T value;

    public Property() {}

    public Property(T initial) {
        this.value = initial;
    }

    public T get() {
        return value;
    }

    /** Read from a thread that does not own the value (UI snapshots, workers). */
    public T peek() {
        return value;
    }

    public void set(T newValue) {
        this.value = newValue;
    }
}
