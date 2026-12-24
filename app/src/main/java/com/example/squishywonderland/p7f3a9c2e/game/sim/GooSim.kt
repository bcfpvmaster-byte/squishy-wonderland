package com.example.squishywonderland.p7f3a9c2e.game.sim

import com.example.squishywonderland.p7f3a9c2e.game.model.FillKind
import com.example.squishywonderland.p7f3a9c2e.game.model.Rgb
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/**
 * 爆浆流心与液滴物理模拟器。
 *
 * 实现思路：
 * - 预分配固定大小的“水滴池”（120 颗小液滴 ModelEntity，共享一个球体 Mesh），
 *   平时不激活（scale 设为 0），爆浆时取出来飞出去，寿命结束后自动缩回，零 GC 压力。
 * - 液滴带湿润高光材质（低粗糙度 0.08），落到托盘上会压扁成“一滩”并播放吧唧声。
 * - 珍珠奶茶填馅会混出黑色大颗粒“珍珠”（弹性更好、颜色深）；气泡填馅会漂浮并“啵啵”破掉。
 * - 托盘上还有一个会慢慢长大的【流心积滩】圆饼，流心越爆越多，看起来就像真流了一桌！
 */
class GooSim(private val parent: Entity) {
    companion object {
        const val POOL_SIZE = 120
    }

    private val sphereMesh: MeshResource = MeshResource.createSphere(1f)
    private val cylMesh: MeshResource = MeshResource.createCylinder(1f, 1f)

    private val dropletEntities = arrayOfNulls<ModelEntity>(POOL_SIZE)
    private val dropletMats = arrayOfNulls<PhysicallyBasedMaterial>(POOL_SIZE)
    private val active = BooleanArray(POOL_SIZE)
    private val isBubble = BooleanArray(POOL_SIZE)
    private val isPearl = BooleanArray(POOL_SIZE)
    private val splatted = BooleanArray(POOL_SIZE)
    private val life = FloatArray(POOL_SIZE)
    private val maxLife = FloatArray(POOL_SIZE)
    private val dx = FloatArray(POOL_SIZE)
    private val dy = FloatArray(POOL_SIZE)
    private val dz = FloatArray(POOL_SIZE)
    private val vx = FloatArray(POOL_SIZE)
    private val vy = FloatArray(POOL_SIZE)
    private val vz = FloatArray(POOL_SIZE)
    private val baseR = FloatArray(POOL_SIZE)
    private val bounceRest = FloatArray(POOL_SIZE)

    private val puddleEntity: ModelEntity
    private val puddleMat: PhysicallyBasedMaterial
    private var puddleAmount = 0f // 积滩体积累计（决定半径）
    private var trayY: Float = -0.09f
    private val random = Random(System.nanoTime())

    /** 液滴啪叽落地回调（局部 X 坐标用于声像）。 */
    var onSplat: ((localX: Float) -> Unit)? = null

    /** 气泡破掉回调。 */
    var onBubblePop: ((localX: Float) -> Unit)? = null

    private var splatSoundBudget = 0

    init {
        for (i in 0 until POOL_SIZE) {
            val mat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE)
            mat.setRoughness(0.09f)
            mat.setMetallic(0f)
            mat.setBaseColor(Color4(1f, 0.6f, 0.1f, 1f))
            val e = ModelEntity(sphereMesh, mat)
            e.setParent(parent)
            e.components[TransformComponent::class.java]?.scaleVector = Vector3(0f, 0f, 0f)
            dropletEntities[i] = e
            dropletMats[i] = mat
        }
        puddleMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE)
        puddleMat.setRoughness(0.11f)
        puddleMat.setBaseColor(Color4(1f, 0.65f, 0.12f, 1f))
        puddleEntity = ModelEntity(cylMesh, puddleMat)
        puddleEntity.setParent(parent)
        puddleEntity.components[TransformComponent::class.java]?.apply {
            position = Vector3(0f, trayY, 0f)
            scaleVector = Vector3(0.001f, 0.002f, 0.001f)
        }
    }

    /** 切换玩具时清掉旧的一桌流心（换新品要干干净净）。 */
    fun clear() {
        for (i in 0 until POOL_SIZE) {
            active[i] = false
            dropletEntities[i]?.components[TransformComponent::class.java]?.scaleVector = Vector3(0f, 0f, 0f)
        }
        puddleAmount = 0f
        updatePuddleScale(0f, 0f)
    }

    fun setTrayLocalY(y: Float) {
        trayY = y
    }

    /**
     * 爆浆！从破壳点向外喷射流心液滴。
     * @param originLocal 爆浆点（玩具局部坐标）
     * @param count 液滴数量
     * @param force 喷射力度（1 左右正常，2 以上像捏爆水管）
     */
    fun burst(originLocal: Vector3, filling: FillKind, c1: Rgb, c2: Rgb, count: Int = 22, force: Float = 1f) {
        var spawned = 0
        for (i in 0 until POOL_SIZE) {
            if (active[i]) continue
            active[i] = true
            splatted[i] = false
            val theta = random.nextFloat() * 6.28318f
            val upBias = random.nextFloat() * 0.85f + 0.15f
            val radial = sqrtSafe(max(0f, 1f - upBias * upBias * 0.5f))
            val dirX = cos(theta) * radial
            val dirZ = sin(theta) * radial
            val speed = (0.55f + random.nextFloat() * 1.05f) * force
            dx[i] = originLocal.x
            dy[i] = originLocal.y
            dz[i] = originLocal.z
            vx[i] = dirX * speed
            vy[i] = upBias * speed * 1.15f + 0.25f
            vz[i] = dirZ * speed
            isBubble[i] = filling == FillKind.BUBBLE
            isPearl[i] = filling == FillKind.PEARL && random.nextFloat() < 0.48f
            baseR[i] = if (isPearl[i]) 0.0085f + random.nextFloat() * 0.003f
                       else if (isBubble[i]) 0.0045f + random.nextFloat() * 0.004f
                       else 0.0055f + random.nextFloat() * 0.0085f
            bounceRest[i] = if (isPearl[i]) 0.48f else if (isBubble[i]) 0.1f else 0.24f
            life[i] = 0f
            maxLife[i] = if (isBubble[i]) 2.2f + random.nextFloat() * 2f else 5.5f + random.nextFloat() * 3.5f

            val mixT = random.nextFloat()
            val color = if (isPearl[i]) Color4(0.035f, 0.015f, 0.008f, 1f)
            else {
                val r = c1.r + (c2.r - c1.r) * mixT
                val g = c1.g + (c2.g - c1.g) * mixT
                val b = c1.b + (c2.b - c1.b) * mixT
                Color4(r, g, b, 1f)
            }
            dropletMats[i]?.setBaseColor(color)
            dropletEntities[i]?.let { e ->
                e.components[TransformComponent::class.java]?.apply {
                    position = Vector3(dx[i], dy[i], dz[i])
                    scaleVector = Vector3(baseR[i], baseR[i], baseR[i])
                }
            }
            spawned++
            if (spawned >= count) break
        }
        // 流心颜色染到积滩上
        if (filling != FillKind.PEARL) {
            puddleMat.setBaseColor(Color4(c1.r, c1.g, c1.b, 1f))
        }
    }

    /** 液滴持续渗出（当软体被捏得狠但没完全破完时，从裂缝慢慢滴汁）。 */
    fun ooze(originLocal: Vector3, c1: Rgb, amount: Int = 2) {
        burst(originLocal, FillKind.GEL, c1, c1, count = amount, force = 0.32f)
    }

    fun step(dtRaw: Float, trayYInLocal: Float) {
        val dt = dtRaw.coerceIn(0.001f, 0.033f)
        trayY = trayYInLocal
        splatSoundBudget = 3
        for (i in 0 until POOL_SIZE) {
            if (!active[i]) continue
            life[i] += dt
            val l = life[i]
            val ml = maxLife[i]
            if (l >= ml) {
                active[i] = false
                dropletEntities[i]?.components[TransformComponent::class.java]?.scaleVector = Vector3(0f, 0f, 0f)
                continue
            }

            // 气泡往上飘，普通液滴受重力下落
            if (isBubble[i]) {
                vy[i] += (0.22f - vy[i]) * dt * 2f
                dx[i] += vx[i] * dt + sin(l * 7f + i) * dt * 0.03f
                dy[i] += vy[i] * dt
                dz[i] += vz[i] * dt + cos(l * 6f + i) * dt * 0.03f
                if (l > ml * 0.72f) {
                    // 气泡生命周期末段“啵”地涨大破掉
                    if (!splatted[i]) {
                        splatted[i] = true
                        if (splatSoundBudget > 0) { splatSoundBudget--; onBubblePop?.invoke(dx[i]) }
                    }
                }
            } else {
                vy[i] -= 6.8f * dt
                dx[i] += vx[i] * dt
                dy[i] += vy[i] * dt
                dz[i] += vz[i] * dt

                val floorY = trayY + baseR[i] * 0.35f
                if (dy[i] <= floorY) {
                    dy[i] = floorY
                    if (vy[i] < -0.15f) {
                        if (isPearl[i]) {
                            // 珍珠 Q 弹，多弹几次
                            vy[i] = -vy[i] * bounceRest[i]
                            vx[i] *= 0.7f; vz[i] *= 0.7f
                        } else {
                            vy[i] = -vy[i] * bounceRest[i]
                            vx[i] *= 0.55f; vz[i] *= 0.55f
                            if (!splatted[i]) {
                                splatted[i] = true
                                puddleAmount += baseR[i] * 0.55f
                                if (splatSoundBudget > 0) { splatSoundBudget--; onSplat?.invoke(dx[i]) }
                            }
                        }
                    } else {
                        vy[i] = 0f
                        vx[i] *= (1f - dt * 8f)
                        vz[i] *= (1f - dt * 8f)
                    }
                }
            }

            // 边界限制（不要飞出太远）
            dx[i] = dx[i].coerceIn(-0.45f, 0.45f)
            dz[i] = dz[i].coerceIn(-0.4f, 0.4f)

            // 淡入淡出尺寸曲线（结束前 0.6 秒缩小回吸）
            val endFade = ((ml - l) / 0.6f).coerceIn(0f, 1f)
            val r = baseR[i] * endFade
            val e = dropletEntities[i] ?: continue
            val t = e.components[TransformComponent::class.java] ?: continue
            t.position = Vector3(dx[i], dy[i], dz[i])
            if (splatted[i] && !isBubble[i] && l > ml * 0.5f) {
                // 落盘摊平的液滴变成小扁片融进积滩
                t.scaleVector = Vector3(r * 1.6f, r * 0.38f, r * 1.6f)
            } else if (isBubble[i] && splatted[i]) {
                t.scaleVector = Vector3(r * 1.8f, r * 1.8f, r * 1.8f)
            } else {
                // 飞行时沿速度方向略微拉长（拉伸形变更有流体感）
                val speed = kotlin.math.sqrt(vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i])
                val stretch = (1f + speed * 0.25f).coerceAtMost(1.9f)
                t.scaleVector = Vector3(r / kotlin.math.sqrt(stretch), r * stretch, r / kotlin.math.sqrt(stretch))
            }
        }

        // 积滩缓缓向四周摊开并衰减一点厚度
        puddleAmount *= (1f - dt * 0.025f)
        updatePuddleScale(puddleAmount, dt)
    }

    private fun updatePuddleScale(amount: Float, dt: Float) {
        val radius = (0.025f + kotlin.math.sqrt(max(0f, amount)) * 0.16f).coerceAtMost(0.15f)
        val target = if (amount < 0.001f) 0.0005f else radius
        val cur = puddleEntity.components[TransformComponent::class.java] ?: return
        val curR = cur.scaleVector.x
        val nr = curR + (target - curR) * if (dt > 0f) kotlin.math.min(1f, dt * 5f) else 1f
        cur.position = Vector3(0f, trayY + 0.0012f, 0f)
        cur.scaleVector = Vector3(nr, 0.0024f, nr * 0.88f)
    }

    private fun sqrtSafe(v: Float) = kotlin.math.sqrt(v)

    fun release() {
        for (i in 0 until POOL_SIZE) {
            try { dropletEntities[i]?.destroy(true) } catch (_: Throwable) {}
        }
        try { puddleEntity.destroy(true) } catch (_: Throwable) {}
        try { sphereMesh.close() } catch (_: Throwable) {}
        try { cylMesh.close() } catch (_: Throwable) {}
    }
}
