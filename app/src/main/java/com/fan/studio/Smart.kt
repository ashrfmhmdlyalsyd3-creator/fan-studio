package com.fan.studio

class Room(val name: String, val reverb: Float, val size: Float, val delay: Float, val delayTime: Float)

val ROOMS = listOf(
    Room("بدون", 0f, 0.5f, 0f, 0.3f),
    Room("كابينة تسجيل", 0.08f, 0.15f, 0f, 0.3f),
    Room("استوديو", 0.16f, 0.4f, 0f, 0.3f),
    Room("قاعة طربية", 0.28f, 0.7f, 0f, 0.3f),
    Room("مسرح كبير", 0.35f, 0.9f, 0.1f, 0.22f),
    Room("صدى واسع", 0.22f, 0.6f, 0.3f, 0.38f),
)

fun Settings.enter(room: Room) {
    reverb = room.reverb
    this.room = room.size
    delay = room.delay
    delayTime = room.delayTime
}

/**
 * One-tap mix. It measures each track and follows fixed engineering rules; it is not a trained AI model.
 */
object SmartMix {
    /** How much louder than the music the voice should sit, in loudness units. */
    private const val VOICE_LEAD = 1.5f

    fun voice(s: Settings) {
        val tune = s.tune
        s.vocalPreset()
        // A light correction unless the singer already chose their own strength.
        s.tune = if (tune > 0f) tune else 0.35f
        s.scale = if (tune > 0f) s.scale else 0
    }

    /** Gives the music a little space where the voice needs to be heard. */
    fun music(s: Settings) {
        s.presence = -2.5f
        s.lowMid = -1f
    }

    /** Track gains that balance the already processed tracks. [voices] marks which ones are singing. */
    fun gains(tracks: List<Audio>, voices: List<Boolean>): List<Float> {
        val loudness = tracks.map { Dsp.loudness(it) }
        val singers = maxOf(1, voices.count { it })
        val backing = maxOf(1, voices.count { !it })
        return loudness.mapIndexed { i, level ->
            if (level <= -69f) return@mapIndexed 1f
            val target = if (voices[i]) -18f + VOICE_LEAD - 10f * kotlin.math.log10(singers.toFloat())
            else -18f - 10f * kotlin.math.log10(backing.toFloat())
            db(target - level).coerceIn(0.1f, 2f)
        }
    }
}
