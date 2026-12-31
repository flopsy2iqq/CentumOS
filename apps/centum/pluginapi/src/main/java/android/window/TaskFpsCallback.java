package android.window;

/** Part of the system API since Android 13. */
public abstract class TaskFpsCallback {
    public abstract void onFpsReported(float fps);
}
