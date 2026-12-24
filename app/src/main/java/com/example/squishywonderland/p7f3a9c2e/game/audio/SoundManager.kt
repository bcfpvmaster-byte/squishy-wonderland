package com.example.squishywonderland.p7f3a9c2e.game.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import com.example.squishywonderland.p7f3a9c2e.R
import com.example.squishywonderland.p7f3a9c2e.game.model.TrayMaterial
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * 立体声解压音效管理器（SoundPool 多路并发 + 世界坐标声像定位 + 随机变调）。
 *
 * 原理：
 * - SoundPool 适合短促高频的碎裂声、落地脆响、捏捏噗叽声（低延迟，可同时响十几个声音）。
 * - 【声像 Panning】把捏捏乐左边的碎片落地声放大左声道，右边的放大右声道，戴耳机时有“声音就在那个位置”的空间感。
 * - 【随机变调 rate】每次播放音调随机浮动 ±8%，连戳 20 下也不会像复读机一样机械。
 * - 背景音乐用 MediaPlayer 循环播放八音盒版《铃儿响叮当》（我们自己合成的原创音色）。
 */
class SoundManager(private val context: Context) {
    companion object {
        const val CRACK_1 = 0
        const val CRACK_2 = 1
        const val CRACK_3 = 2
        const val PEEL = 3
        const val SQUISH = 4
        const val POP = 5
        const val SPLAT = 6
        const val SHARD_CERAMIC = 7
        const val SHARD_WOOD = 8
        const val SHARD_SILICONE = 9
        const val CRUSH = 10
        const val REBOUND = 11
        const val BELL = 12
        const val SQUISH_LOOP = 13
        const val SQUISH_DEEP = 14
        const val SPLAT_JUICY = 15
        const val REBOUND_POP = 16

        private val RES_IDS = intArrayOf(
            R.raw.crack_1, R.raw.crack_2, R.raw.crack_3,
            R.raw.peel, R.raw.squish, R.raw.pop, R.raw.splat,
            R.raw.shard_ceramic, R.raw.shard_wood, R.raw.shard_silicone,
            R.raw.crush, R.raw.rebound, R.raw.bell,
            R.raw.squish_loop, R.raw.squish_deep, R.raw.splat_juicy, R.raw.rebound_pop,
        )
    }

    private val pool: SoundPool
    private val sampleIds = IntArray(RES_IDS.size)
    private val loadedIds = ConcurrentHashMap<Int, Boolean>()
    private val random = Random(System.nanoTime())

    @Volatile var soundEnabled: Boolean = true
    @Volatile var bgmEnabled: Boolean = false
        private set

    private var mediaPlayer: MediaPlayer? = null
    private var released = false

    // 连续揉捏循环声道状态：手一直揉时保持一条循环流，每帧平滑改音量/音调，避免断续“突突”声
    private var rubStreamId: Int = 0
    private var rubVolSmooth: Float = 0f
    private var rubIdleFrames: Int = 0

    // 节流：同类声音最短间隔（毫秒），避免一帧内几十个碎片一起响导致削波爆音
    private val lastPlayMs = LongArray(RES_IDS.size)

    init {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        pool = SoundPool.Builder().setMaxStreams(16).setAudioAttributes(attrs).build()
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                synchronized(loadedIds) { loadedIds[sampleId] = true }
            }
        }
        for (i in RES_IDS.indices) {
            try {
                val sampleId = pool.load(context, RES_IDS[i], 1)
                sampleIds[i] = sampleId
            } catch (_: Throwable) {
                sampleIds[i] = 0
            }
        }
    }

    /**
     * 播放一个音效。
     * @param index 上面常量定义的音效编号
     * @param pan 声像位置 -1（最左）.. 0（正中）.. +1（最右）
     * @param volume 音量 0..1
     * @param pitch 基准音调（1 = 原调）
     * @param pitchJitter 随机变调幅度（0.08 表示 ±8%）
     * @param minIntervalMs 同类声音最小间隔毫秒数
     */
    fun play(
        index: Int,
        pan: Float = 0f,
        volume: Float = 0.8f,
        pitch: Float = 1f,
        pitchJitter: Float = 0.08f,
        minIntervalMs: Int = 30,
    ) {
        if (released || !soundEnabled || index !in sampleIds.indices) return
        val sid = sampleIds[index]
        if (sid == 0) return
        val loaded = synchronized(loadedIds) { loadedIds[sid] == true }
        if (!loaded) return

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastPlayMs[index] < minIntervalMs) return
        lastPlayMs[index] = now

        // 等功率声像公式：左 = cos(theta), 右 = sin(theta)，theta 在 0..PI/2
        val p = pan.coerceIn(-1f, 1f)
        val theta = (p + 1f) * 0.25f * Math.PI.toFloat()
        val lv = (cos(theta) * volume).coerceIn(0f, 1f)
        val rv = (sin(theta) * volume).coerceIn(0f, 1f)
        val rate = (pitch * (1f + (random.nextFloat() - 0.5f) * 2f * pitchJitter)).coerceIn(0.4f, 2.4f)
        try {
            pool.play(sid, lv, rv, 1, 0, rate)
        } catch (_: Throwable) {
            // 音频设备被占用时静默忽略，不影响玩法
        }
    }

    fun playCrack(pan: Float, intensity: Float = 1f) {
        val pick = CRACK_1 + random.nextInt(3)
        play(pick, pan = pan, volume = (0.55f + intensity * 0.4f).coerceAtMost(1f), pitch = 0.95f, pitchJitter = 0.14f, minIntervalMs = 24)
    }

    fun playBounce(mat: TrayMaterial, pan: Float, speed: Float) {
        val id = when (mat) {
            TrayMaterial.CERAMIC -> SHARD_CERAMIC
            TrayMaterial.WOOD -> SHARD_WOOD
            TrayMaterial.SILICONE -> SHARD_SILICONE
        }
        val vol = (0.25f + speed * 0.4f).coerceIn(0.2f, 0.95f)
        play(id, pan = pan, volume = vol, pitch = (0.92f + speed * 0.08f), pitchJitter = 0.12f, minIntervalMs = 32)
    }

    fun playSquish(pan: Float = 0f, volume: Float = 0.55f) {
        play(SQUISH, pan = pan, volume = volume, pitch = 0.92f, pitchJitter = 0.15f, minIntervalMs = 95)
    }

    fun toggleBgm(enable: Boolean): Boolean {
        bgmEnabled = enable
        try {
            if (enable) {
                if (mediaPlayer == null) {
                    mediaPlayer = MediaPlayer.create(context, R.raw.bgm_jingle)?.apply {
                        isLooping = true
                        setVolume(0.18f, 0.18f)
                    }
                }
                mediaPlayer?.let { if (!it.isPlaying) it.start() }
            } else {
                mediaPlayer?.let { if (it.isPlaying) it.pause() }
            }
        } catch (_: Throwable) {
            bgmEnabled = false
        }
        return bgmEnabled
    }

    /** 更新连续湿黏揉捏循环声：intensity 0..1 表示揉捏强度/手速，每帧调用，内部做平滑包络。 */
    fun updateRubLoop(intensity: Float, pan: Float = 0f) {
        if (released || !soundEnabled) return
        val target = intensity.coerceIn(0f, 1f)
        rubVolSmooth = rubVolSmooth * 0.78f + target * 0.22f
        val sid = sampleIds[SQUISH_LOOP]
        if (sid == 0 || synchronized(loadedIds) { loadedIds[sid] != true }) return
        try {
            if (rubStreamId == 0) {
                if (rubVolSmooth < 0.03f) return
                val p = pan.coerceIn(-1f, 1f)
                val theta = (p + 1f) * 0.25f * Math.PI.toFloat()
                rubStreamId = pool.play(sid, (cos(theta) * rubVolSmooth).coerceIn(0f, 1f), (sin(theta) * rubVolSmooth).coerceIn(0f, 1f), 1, -1, 0.95f)
            } else {
                val vol = if (rubVolSmooth < 0.025f) 0f else (rubVolSmooth * 0.85f).coerceIn(0f, 0.9f)
                pool.setVolume(rubStreamId, vol, vol)
                pool.setRate(rubStreamId, (0.85f + rubVolSmooth * 0.45f).coerceIn(0.75f, 1.5f))
            }
        } catch (_: Throwable) {}
    }

    /** 停止循环揉捏声（松手离开玩具或关闭音效时调用）。 */
    fun stopRubLoop() {
        rubVolSmooth = 0f
        if (rubStreamId != 0) {
            try { pool.stop(rubStreamId) } catch (_: Throwable) {}
            rubStreamId = 0
        }
    }

    fun playDeepSquish(pan: Float = 0f, volume: Float = 0.75f) {
        play(SQUISH_DEEP, pan = pan, volume = volume, pitch = 0.95f, pitchJitter = 0.14f, minIntervalMs = 70)
    }

    fun playJuicySplat(pan: Float = 0f, volume: Float = 0.85f) {
        play(SPLAT_JUICY, pan = pan, volume = volume, pitch = 0.96f, pitchJitter = 0.12f, minIntervalMs = 90)
    }

    fun playReboundPop(volume: Float = 0.5f) {
        play(REBOUND_POP, pan = 0f, volume = volume.coerceIn(0.15f, 0.8f), pitch = 1f, pitchJitter = 0.18f, minIntervalMs = 140)
    }

    fun release() {
        if (released) return
        released = true
        stopRubLoop()
        try { pool.release() } catch (_: Throwable) {}
        try {
            mediaPlayer?.release()
            mediaPlayer = null
        } catch (_: Throwable) {}
    }
}
