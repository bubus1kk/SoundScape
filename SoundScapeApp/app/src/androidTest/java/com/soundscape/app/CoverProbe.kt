package com.soundscape.app

import android.os.Debug
import android.os.SystemClock
import android.view.Choreographer
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

/** Diagnostic only. Sample real vsync delivery, independent of the Compose test clock. */
internal suspend fun probeFrames(label: String, load: suspend (Long) -> String) = coroutineScope {
    val frames = mutableListOf<Long>()
    val callback = object : Choreographer.FrameCallback {
        override fun doFrame(time: Long) {
            frames.add(time)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }
    val java = AtomicLong()
    val native = AtomicLong()
    val sampler = launch(Dispatchers.Default) {
        while (true) {
            val runtime = Runtime.getRuntime()
            java.set(maxOf(java.get(), runtime.totalMemory() - runtime.freeMemory()))
            native.set(maxOf(native.get(), Debug.getNativeHeapAllocatedSize()))
            delay(20)
        }
    }
    withContext(Dispatchers.Main) { Choreographer.getInstance().postFrameCallback(callback) }
    delay(80)
    fun gc() = Debug.getRuntimeStat("art.gc.gc-count").toInt()
    val before = gc()
    val cpu = android.os.Process.getElapsedCpuTime()
    val start = SystemClock.elapsedRealtime()
    try {
        val result = load(start)
        val elapsed = SystemClock.elapsedRealtime() - start
        delay(100)
        withContext(Dispatchers.Main) { Choreographer.getInstance().removeFrameCallback(callback) }
        val gaps = frames.zipWithNext { a, b -> (b - a) / 1000000 }.sorted()
        android.util.Log.i("CoverProbe", "$label $result elapsed=$elapsed cpu=${android.os.Process.getElapsedCpuTime()-cpu} " +
            "frames=${gaps.size} slow=${gaps.count { it > 25 }} max=${gaps.lastOrNull()} " +
            "p95=${gaps.getOrNull(gaps.size * 95 / 100)} java=${java.get()} native=${native.get()} gc=${gc()-before}")
    } finally {
        sampler.cancel()
        withContext(Dispatchers.Main) { Choreographer.getInstance().removeFrameCallback(callback) }
    }
}
