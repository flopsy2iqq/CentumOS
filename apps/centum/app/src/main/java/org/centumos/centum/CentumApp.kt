package org.centumos.centum

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import org.centumos.centum.core.Engine
import org.centumos.centum.core.Snapshot
import java.util.concurrent.Executors

class CentumApp : Application() {
    val engine by lazy { Engine(this) }

    @Volatile
    var snapshot: Snapshot? = null
        private set

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // SharedPreferences keeps only a weak reference, so the listener has to live here.
    private val chargeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && "charge_" in key) ChargeGuard.start(this)
        if (key != null && "clock_look" in key) ClockWidget.drawAll(this)
    }

    override fun onCreate() {
        super.onCreate()
        engine.listen(chargeListener)
    }

    /** Runs [work] off the main thread, reads the system again and calls [done] on the main thread. */
    fun <T> change(work: (Engine) -> T, done: (T) -> Unit) = background({
        val result = work(it)
        snapshot = it.snapshot()
        result
    }, done)

    fun <T> background(work: (Engine) -> T, done: (T) -> Unit = {}) = worker.execute {
        val result = work(engine)
        main.post { done(result) }
    }
}

val Context.centum get() = applicationContext as CentumApp
