package com.fan.studio

/** The RNNoise neural network (native). Plugged into the mixer the first time a track is processed. */
object Rnnoise {
    external fun process(input: FloatArray): FloatArray

    fun install() {
        if (Neural.engine != null) return
        runCatching { System.loadLibrary("fanrn"); Neural.engine = ::process }
    }
}
