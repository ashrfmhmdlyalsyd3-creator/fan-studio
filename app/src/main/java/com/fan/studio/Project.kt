package com.fan.studio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class Track(var name: String, val file: String) {
    var gain = 1f
    var pan = 0f
    var vocal = false
    var mute = false
    var solo = false
    var offsetMs = 0
    var trimStart = 0f
    var trimEnd = 0f
    val fx = Settings()

    /** Anything that changes the processed sound; used as the cache key. */
    fun key() = "$file:$trimStart:$trimEnd:" + fxJson(fx)
}

private fun fxJson(s: Settings) = JSONObject()
    .put("denoise", s.denoise.toDouble()).put("lowCut", s.lowCut).put("tune", s.tune.toDouble())
    .put("key", s.key).put("scale", s.scale).put("bass", s.bass.toDouble()).put("lowMid", s.lowMid.toDouble())
    .put("presence", s.presence.toDouble()).put("treble", s.treble.toDouble()).put("compress", s.compress.toDouble())
    .put("deEss", s.deEss.toDouble()).put("reverb", s.reverb.toDouble()).put("room", s.room.toDouble())
    .put("delay", s.delay.toDouble()).put("delayTime", s.delayTime.toDouble()).put("chorus", s.chorus.toDouble())
    .put("flanger", s.flanger.toDouble()).put("semitones", s.semitones.toDouble()).put("speed", s.speed.toDouble()).put("color", s.color)
    .put("level", s.level).put("deRoom", s.deRoom.toDouble()).put("autoEq", s.autoEq.toDouble()).put("ride", s.ride.toDouble())
    .put("warmth", s.warmth.toDouble()).put("duck", s.duck.toDouble())

private fun JSONObject.f(name: String, fallback: Float = 0f) = optDouble(name, fallback.toDouble()).toFloat()

class Project(val directory: File, var name: String) {
    val tracks = mutableListOf<Track>()

    fun file(track: Track) = File(directory, track.file)
    fun newFile() = "t${System.currentTimeMillis()}.wav"

    fun save() {
        val array = JSONArray()
        for (t in tracks) array.put(JSONObject().put("name", t.name).put("file", t.file).put("gain", t.gain.toDouble())
            .put("vocal", t.vocal).put("pan", t.pan.toDouble()).put("mute", t.mute).put("solo", t.solo).put("offset", t.offsetMs)
            .put("trimStart", t.trimStart.toDouble()).put("trimEnd", t.trimEnd.toDouble()).put("fx", fxJson(t.fx)))
        val temp = File(directory, "project.tmp")
        temp.writeText(JSONObject().put("name", name).put("tracks", array).toString())
        temp.renameTo(File(directory, "project.json"))
    }

    companion object {
        fun root(context: Context) = File(context.filesDir, "projects").apply { mkdirs() }

        fun create(context: Context, name: String): Project {
            val directory = File(root(context), System.currentTimeMillis().toString()).apply { mkdirs() }
            return Project(directory, name).also { it.save() }
        }

        fun all(context: Context) = (root(context).listFiles() ?: emptyArray<File>())
            .sortedByDescending { it.name }.mapNotNull { load(it) }

        fun load(directory: File): Project? = runCatching {
            val json = JSONObject(File(directory, "project.json").readText())
            val project = Project(directory, json.getString("name"))
            val array = json.getJSONArray("tracks")
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val t = Track(o.getString("name"), o.getString("file"))
                t.gain = o.f("gain", 1f); t.pan = o.f("pan"); t.mute = o.optBoolean("mute"); t.vocal = o.optBoolean("vocal"); t.solo = o.optBoolean("solo")
                t.offsetMs = o.optInt("offset"); t.trimStart = o.f("trimStart"); t.trimEnd = o.f("trimEnd")
                val j = o.getJSONObject("fx")
                t.fx.apply {
                    denoise = j.f("denoise"); lowCut = j.optBoolean("lowCut"); tune = j.f("tune"); key = j.optInt("key")
                    scale = j.optInt("scale", 1); bass = j.f("bass"); lowMid = j.f("lowMid"); presence = j.f("presence")
                    treble = j.f("treble"); compress = j.f("compress"); deEss = j.f("deEss"); reverb = j.f("reverb")
                    room = j.f("room", 0.5f); delay = j.f("delay"); delayTime = j.f("delayTime", 0.3f)
                    chorus = j.f("chorus"); flanger = j.f("flanger"); semitones = j.f("semitones"); speed = j.f("speed", 1f); color = j.optInt("color")
                    level = j.optBoolean("level"); deRoom = j.f("deRoom"); autoEq = j.f("autoEq"); ride = j.f("ride")
                    warmth = j.f("warmth"); duck = j.f("duck")
                }
                project.tracks.add(t)
            }
            project
        }.getOrNull()
    }
}

/** Processes and mixes a project, remembering processed tracks until their settings change. */
object Renderer {
    private val cache = HashMap<String, Audio>()

    fun track(project: Project, t: Track): Audio = synchronized(cache) {
        cache.getOrPut(t.key()) {
            var audio = Wav.read(project.file(t))
            val from = (t.trimStart * RATE).toInt().coerceIn(0, audio.size)
            val to = (audio.size - (t.trimEnd * RATE).toInt()).coerceIn(from, audio.size)
            if (from > 0 || to < audio.size) {
                val original = audio
                audio = original.map { it.copyOfRange(from, to) }
            }
            // Old versions of the same track are no longer needed.
            cache.keys.removeAll { it.startsWith(t.file + ":") }
            Rnnoise.install()
            Mixer.process(audio, t.fx)
        }
    }

    fun mix(project: Project, skip: Track? = null): Audio {
        val solo = project.tracks.any { it.solo }
        val active = project.tracks.filter { it !== skip && !it.mute && (!solo || it.solo) }
        val mix = Mixer.mix(active.map { Layer(track(project, it), it.gain, it.pan, it.offsetMs * (RATE / 1000), it.vocal, it.fx.duck) })
        return if (mix.peak() > db(-1f)) Dsp.limit(mix, -1f) else mix
    }
}
