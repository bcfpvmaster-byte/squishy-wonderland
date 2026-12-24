package com.example.squishywonderland.p7f3a9c2e.game.sim

import com.example.squishywonderland.p7f3a9c2e.game.mesh.DynamicSoftMesh
import com.example.squishywonderland.p7f3a9c2e.game.mesh.ShellTopology
import com.example.squishywonderland.p7f3a9c2e.game.model.TempMode
import com.example.squishywonderland.p7f3a9c2e.game.model.ToySpec
import com.example.squishywonderland.p7f3a9c2e.game.model.TrayMaterial
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 蜡壳碎裂与碎片物理模拟器。
 *
 * 核心机制：
 * 1. 每个 Voronoi 格子有独立的“损伤值 damage”（0..1+）：
 *    - 0.35 以下完好（光滑 PBR 蜡面）；
 *    - 0.35~1.0 出现裂纹（沿格子边界顶点变黑、格子之间微微翘起分离）；
 *    - 超过 1.0 碎裂脱落：该格子从软壳上剥离，变成一个独立的刚体碎片飞出去。
 * 2. 刚体碎片在空中旋转、下落，落到托盘上按【托盘材质弹性系数】弹跳，并发出对应材质的立体声脆响。
 * 3. 落在托盘上的碎片可以被手指/手势【二次碾碎】：越碾越扁、碎成渣渣，同时加分！
 * 4. 支持【剥壳】扯下一片、【嵌回软芯】把碎壳混进凝胶里（ crunch mix-in 玩法）。
 *
 * 性能技巧：所有碎片都还在同一个蜡壳 Mesh 里（只改每个格子的顶点坐标和法线），
 * 所以 160 个碎片同时飞也【只占 1 次 DrawCall】，在一体机设备上非常流畅。
 */
class WaxShellSim(
    val topo: ShellTopology,
    var spec: ToySpec,
) {
    companion object {
        const val INTACT = 0       // 完好
        const val CRACKED = 1      // 裂纹状态（还没掉）
        const val DETACHED = 2     // 空中飞散的碎片
        const val ON_TRAY = 3      // 落在托盘上的碎片（可二次碾碎）
        const val EMBEDDED = 4     // 被嵌回软芯里的碎壳颗粒
    }

    val state = IntArray(topo.cellCount)
    val damage = FloatArray(topo.cellCount)
    val crushCount = IntArray(topo.cellCount)

    // 刚体状态（位置、线速度、四元数旋转、角速度）
    private val px = FloatArray(topo.cellCount)
    private val py = FloatArray(topo.cellCount)
    private val pz = FloatArray(topo.cellCount)
    private val vx = FloatArray(topo.cellCount)
    private val vy = FloatArray(topo.cellCount)
    private val vz = FloatArray(topo.cellCount)
    private val qx = FloatArray(topo.cellCount) { 0f }
    private val qy = FloatArray(topo.cellCount) { 0f }
    private val qz = FloatArray(topo.cellCount) { 0f }
    private val qw = FloatArray(topo.cellCount) { 1f }
    private val wx = FloatArray(topo.cellCount)
    private val wy = FloatArray(topo.cellCount)
    private val wz = FloatArray(topo.cellCount)
    private val scaleXZ = FloatArray(topo.cellCount) { 1f }
    private val scaleY = FloatArray(topo.cellCount) { 1f }
    private val bounceCooldown = FloatArray(topo.cellCount)
    private val cellCurX = FloatArray(topo.cellCount)
    private val cellCurY = FloatArray(topo.cellCount)
    private val cellCurZ = FloatArray(topo.cellCount)
    private val rotM = FloatArray(topo.cellCount * 9) // 3x3 旋转矩阵缓存

    /** 外部回调：格子碎裂脱落（格子编号、世界/玩具局部位置、飞溅力度）。 */
    var onCellDetach: ((cell: Int, pos: Vector3, burstForce: Float) -> Unit)? = null

    /** 外部回调：碎片落地弹跳（材质、局部 X 坐标用于声像、冲击速度、是否直接落在托盘内）。 */
    var onShardBounce: ((mat: TrayMaterial, localX: Float, impactSpeed: Float, onTray: Boolean) -> Unit)? = null

    /** 外部回调：碾碎碎片（本次碾到的碎片数、局部 X 坐标）。 */
    var onCrush: ((count: Int, localX: Float) -> Unit)? = null

    /** 累计得分（碾碎碎片、爆浆都可以加分）。 */
    var crushScore: Int = 0
        private set

    /** 托盘表面在【玩具局部空间】的 Y 坐标（玩具中心在原点，托盘在它下方 ry 附近）。 */
    var trayLocalY: Float = -spec.ry - 0.016f

    /** 托盘半宽（超出托盘范围落在更大桌面上，不会掉到虚空里）。 */
    var trayHalfX: Float = 0.30f
    var trayHalfZ: Float = 0.22f

    private val random = Random(System.nanoTime())

    fun reset() {
        for (k in 0 until topo.cellCount) {
            state[k] = INTACT
            damage[k] = 0f
            crushCount[k] = 0
            px[k] = topo.cellCentroid[k * 3]
            py[k] = topo.cellCentroid[k * 3 + 1]
            pz[k] = topo.cellCentroid[k * 3 + 2]
            vx[k] = 0f; vy[k] = 0f; vz[k] = 0f
            qx[k] = 0f; qy[k] = 0f; qz[k] = 0f; qw[k] = 1f
            wx[k] = 0f; wy[k] = 0f; wz[k] = 0f
            scaleXZ[k] = 1f; scaleY[k] = 1f
            bounceCooldown[k] = 0f
            cellCurX[k] = px[k]; cellCurY[k] = py[k]; cellCurZ[k] = pz[k]
        }
        crushScore = 0
        rebuildAllRotMatrices()
    }

    init {
        reset()
    }

    /** 破坏百分比（0..100）：脱落、嵌回、碾碎算破坏，裂纹按损伤折算。 */
    fun brokenPercent(): Int {
        var sum = 0f
        val kCount = topo.cellCount
        for (k in 0 until kCount) {
            sum += when (state[k]) {
                INTACT -> min(0.34f, damage[k])
                CRACKED -> 0.45f + damage[k] * 0.4f
                else -> 1f
            }
        }
        return ((sum / kCount) * 100f).toInt().coerceIn(0, 100)
    }

    /** 当前已经飞到/落到托盘上的碎片数量。 */
    fun countLooseShards(): Int {
        var c = 0
        for (k in state.indices) if (state[k] == DETACHED || state[k] == ON_TRAY) c++
        return c
    }

    /**
     * 施加一个即时伤害冲击（比如手指重点戳一下、或者捏爆一次）。
     * @return 本次新碎裂脱落的格子数量
     */
    fun applyImpact(
        pointX: Float, pointY: Float, pointZ: Float,
        radius: Float, power: Float,
        temp: TempMode,
        dirX: Float = 0f, dirY: Float = 0f, dirZ: Float = 0f,
    ): Int {
        val brittle = spec.brittleness * temp.brittleMul / spec.waxLayers.coerceAtLeast(1)
        var detached = 0
        for (k in 0 until topo.cellCount) {
            if (state[k] == DETACHED || state[k] == ON_TRAY || state[k] == EMBEDDED) continue
            val dx = cellCurX[k] - pointX
            val dy = cellCurY[k] - pointY
            val dz = cellCurZ[k] - pointZ
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            val r = radius.coerceAtLeast(0.015f)
            if (dist > r * 2.1f) continue
            val fall = max(0f, 1f - dist / (r * 2.1f))
            damage[k] += power * brittle * (0.35f + 0.65f * fall)
            if (damage[k] >= 1f) {
                detachCell(k, dirX, dirY, dirZ, power * 22f, burst = true)
                detached++
            } else if (damage[k] >= 0.35f) {
                state[k] = CRACKED
            }
        }
        return detached
    }

    /** 每帧由持续接触（手指按住不动、持续捏压）累积蜡壳损伤。 */
    fun applyContinuousContacts(
        contacts: List<SoftBodySim.Contact>,
        dt: Float,
        temp: TempMode,
    ): Int {
        if (contacts.isEmpty()) return 0
        val layerMul = 1f / spec.waxLayers.coerceAtLeast(1)
        var detached = 0
        for (k in 0 until topo.cellCount) {
            val st = state[k]
            if (st != INTACT && st != CRACKED) continue
            var dmgAdd = 0f
            var pushX = 0f; var pushY = 0f; var pushZ = 0f
            for (c in contacts) {
                val dx = cellCurX[k] - c.px
                val dy = cellCurY[k] - c.py
                val dz = cellCurZ[k] - c.pz
                val dist = sqrt(dx * dx + dy * dy + dz * dz)
                val r = c.radius * 1.55f
                if (dist < r) {
                    val fall = 1f - dist / r
                    // 不同手势伤害速率：戳、满把捏爆伤害最高，捏合持续压也会裂
                    val rate = when (c.kind) {
                        SoftBodySim.ContactKind.POKE -> 15f
                        SoftBodySim.ContactKind.GRASP -> 18f
                        SoftBodySim.ContactKind.PINCH -> 12f
                        SoftBodySim.ContactKind.PEEL -> 20f
                        SoftBodySim.ContactKind.STRETCH -> 11f
                    }
                    dmgAdd += rate * c.depth * 28f * fall * dt
                    pushX += c.qx * c.depth * fall
                    pushY += c.qy * c.depth * fall
                    pushZ += c.qz * c.depth * fall
                }
            }
            if (dmgAdd > 0f) {
                damage[k] += dmgAdd * spec.brittleness * temp.brittleMul * layerMul
                if (damage[k] >= 1f) {
                    val pl = sqrt(pushX * pushX + pushY * pushY + pushZ * pushZ)
                    val nx: Float; val ny: Float; val nz: Float
                    if (pl > 1e-4f) { nx = pushX / pl; ny = pushY / pl; nz = pushZ / pl }
                    else { nx = topo.cellOutwardDir[k * 3]; ny = topo.cellOutwardDir[k * 3 + 1]; nz = topo.cellOutwardDir[k * 3 + 2] }
                    detachCell(k, nx, ny, nz, 1.4f, burst = false)
                    detached++
                } else if (damage[k] >= 0.35f) {
                    state[k] = CRACKED
                }
            }
        }
        return detached
    }

    /** 把一个格子变成脱离软壳的刚体碎片。 */
    private fun detachCell(k: Int, dirX: Float, dirY: Float, dirZ: Float, impulseSpeed: Float, burst: Boolean) {
        state[k] = DETACHED
        px[k] = cellCurX[k]
        py[k] = cellCurY[k]
        pz[k] = cellCurZ[k]
        // 外法方向 + 打击方向混合，让碎片呈扇形飞溅并落在周围托盘上
        val ox = topo.cellOutwardDir[k * 3]
        val oy = topo.cellOutwardDir[k * 3 + 1]
        val oz = topo.cellOutwardDir[k * 3 + 2]
        var vxDir = ox * 0.65f + dirX * 0.85f + (random.nextFloat() - 0.5f) * 0.35f
        var vyDir = oy * 0.4f + dirY * 0.4f + 0.55f + random.nextFloat() * 0.35f
        var vzDir = oz * 0.65f + dirZ * 0.85f + (random.nextFloat() - 0.5f) * 0.35f
        val len = sqrt(vxDir * vxDir + vyDir * vyDir + vzDir * vzDir).coerceAtLeast(1e-4f)
        vxDir /= len; vyDir /= len; vzDir /= len
        val spd = impulseSpeed.coerceIn(0.45f, 2.6f)
        vx[k] = vxDir * spd
        vy[k] = (vyDir * spd).coerceAtLeast(0.25f)
        vz[k] = vzDir * spd
        wx[k] = (random.nextFloat() - 0.5f) * 14f
        wy[k] = (random.nextFloat() - 0.5f) * 14f
        wz[k] = (random.nextFloat() - 0.5f) * 14f
        onCellDetach?.invoke(k, Vector3(px[k], py[k], pz[k]), spd)
    }

    /** 剥壳手势：把手指附近半径内的蜡壳连成一片撕下来，沿拉扯方向飞出去。 */
    fun peelAt(localPos: Vector3, radius: Float, pullDir: Vector3, force: Float): Int {
        var n = 0
        val pullLen = pullDir.length().coerceAtLeast(1e-4f)
        val dx = pullDir.x / pullLen; val dy = pullDir.y / pullLen; val dz = pullDir.z / pullLen
        // 第一次 peel 时先撕开周围一圈裂纹（更真实）
        for (k in 0 until topo.cellCount) {
            if (state[k] != INTACT && state[k] != CRACKED) continue
            val cx = cellCurX[k] - localPos.x
            val cy = cellCurY[k] - localPos.y
            val cz = cellCurZ[k] - localPos.z
            val d = sqrt(cx * cx + cy * cy + cz * cz)
            if (d < radius * 1.45f) {
                if (d < radius) {
                    detachCell(k, dx, dy * 0.5f + 0.15f, dz, force, burst = false)
                    n++
                } else {
                    damage[k] = max(damage[k], 0.55f)
                    state[k] = CRACKED
                }
            }
        }
        return n
    }

    /** 二次碾碎：按压托盘区域，把落在盘子里的碎片压扁、碎成渣。 */
    fun crushAt(localX: Float, localZ: Float, radius: Float, strength: Float = 1f): Int {
        var crushed = 0
        for (k in 0 until topo.cellCount) {
            if (state[k] != ON_TRAY && state[k] != DETACHED) continue
            val dx = px[k] - localX
            val dz = pz[k] - localZ
            val d = sqrt(dx * dx + dz * dz)
            if (d < radius) {
                crushCount[k]++
                crushed++
                // 压扁并缩小，并向四周溅开一点点
                scaleY[k] = max(0.18f, scaleY[k] * (0.58f - strength * 0.08f))
                scaleXZ[k] = max(0.38f, scaleXZ[k] * (0.88f - strength * 0.05f))
                val scatter = 0.06f * (1f - d / radius)
                vx[k] += (if (d > 1e-4f) dx / d else (random.nextFloat() - 0.5f)) * scatter
                vz[k] += (if (d > 1e-4f) dz / d else (random.nextFloat() - 0.5f)) * scatter
                vy[k] = 0.25f * (1f - d / radius)
                if (state[k] == DETACHED) py[k] = max(py[k], trayLocalY + 0.012f)
            }
        }
        if (crushed > 0) {
            var maxCc = 1
            for (k in crushCount.indices) if (crushCount[k] > maxCc) maxCc = crushCount[k]
            crushScore += crushed * 10 * min(maxCc, 4)
            onCrush?.invoke(crushed, localX)
        }
        return crushed
    }

    /** 把托盘上最多 maxCount 片碎壳嵌回软芯里（作为脆脆的混料）。 */
    fun embedTrayShards(maxCount: Int = 24): Int {
        var n = 0
        for (k in 0 until topo.cellCount) {
            if (n >= maxCount) break
            if (state[k] == ON_TRAY || state[k] == DETACHED) {
                state[k] = EMBEDDED
                scaleXZ[k] = 0.78f
                scaleY[k] = 0.62f
                n++
            }
        }
        return n
    }

    /**
     * 推进碎片刚体运动，并把所有蜡壳顶点写入 shellMesh。
     * @param trayMat 当前托盘材质（决定弹性系数）
     * @param trayYInToyLocal 托盘上表面在玩具局部空间的 Y
     */
    fun stepAndWrite(
        dtRaw: Float,
        soft: SoftBodySim,
        mesh: DynamicSoftMesh,
        trayMat: TrayMaterial,
        trayYInToyLocal: Float,
    ) {
        val dt = dtRaw.coerceIn(0.001f, 0.033f)
        trayLocalY = trayYInToyLocal
        val K = topo.cellCount
        val rest = topo.basePositions
        val shellOffset = topo.shellOffset

        // 先更新完好/裂纹格子的“当前位置估计”（供碰撞/伤害查询）
        for (k in 0 until K) {
            if (state[k] == INTACT || state[k] == CRACKED) {
                var sumX = 0f; var sumY = 0f; var sumZ = 0f
                val vs = topo.cellVertStart[k]
                val vc = topo.cellVertCount[k]
                for (i in 0 until vc) {
                    val bv = topo.shellBaseVert[vs + i]
                    sumX += soft.pos[bv * 3]; sumY += soft.pos[bv * 3 + 1]; sumZ += soft.pos[bv * 3 + 2]
                }
                if (vc > 0) { sumX /= vc; sumY /= vc; sumZ /= vc }
                cellCurX[k] = sumX; cellCurY[k] = sumY; cellCurZ[k] = sumZ
            }
        }

        // 碎片刚体积分
        var bounceSoundBudget = 3 // 每帧最多播 3 个落地声，避免满屏碎片落地时炸耳朵
        val gravity = 7.6f
        for (k in 0 until K) {
            bounceCooldown[k] = max(0f, bounceCooldown[k] - dt)
            if (state[k] == DETACHED || state[k] == ON_TRAY) {
                vy[k] -= gravity * dt
                px[k] += vx[k] * dt
                py[k] += vy[k] * dt
                pz[k] += vz[k] * dt

                // 更新四元数旋转（角速度积分）
                val ox = wx[k] * 0.5f * dt
                val oy = wy[k] * 0.5f * dt
                val oz = wz[k] * 0.5f * dt
                val oldX = qx[k]; val oldY = qy[k]; val oldZ = qz[k]; val oldW = qw[k]
                var nqx = oldX + (ox * oldW + oy * oldZ - oz * oldY)
                var nqy = oldY + (oy * oldW + oz * oldX - ox * oldZ)
                var nqz = oldZ + (oz * oldW + ox * oldY - oy * oldX)
                var nqw = oldW - (ox * oldX + oy * oldY + oz * oldZ)
                val ql = sqrt(nqx * nqx + nqy * nqy + nqz * nqz + nqw * nqw).coerceAtLeast(1e-6f)
                qx[k] = nqx / ql; qy[k] = nqy / ql; qz[k] = nqz / ql; qw[k] = nqw / ql
                writeQuatMatrix(k)

                // 判断落点在不在托盘内
                val inTray = kotlin.math.abs(px[k]) <= trayHalfX && kotlin.math.abs(pz[k]) <= trayHalfZ
                val groundY = trayYInToyLocal + topo.cellRestR[k] * 0.22f * scaleY[k] + 0.002f
                if (py[k] <= groundY) {
                    py[k] = groundY
                    if (vy[k] < -0.08f) {
                        val impact = -vy[k]
                        vy[k] = impact * trayMat.restitution
                        // 水平方向摩擦损耗 + 弹跳旋转
                        vx[k] *= 0.78f
                        vz[k] *= 0.78f
                        wx[k] *= 0.7f; wy[k] *= 0.7f; wz[k] *= 0.7f
                        wx[k] += (random.nextFloat() - 0.5f) * impact * 5f
                        wz[k] += (random.nextFloat() - 0.5f) * impact * 5f
                        if (bounceCooldown[k] <= 0f && bounceSoundBudget > 0 && impact > 0.12f) {
                            bounceCooldown[k] = 0.09f
                            bounceSoundBudget--
                            onShardBounce?.invoke(trayMat, px[k], impact, inTray)
                        }
                    } else {
                        // 停止弹跳后在盘面上滑动减速
                        vy[k] = 0f
                        vx[k] *= (1f - dt * 7f)
                        vz[k] *= (1f - dt * 7f)
                        wx[k] *= (1f - dt * 10f)
                        wy[k] *= (1f - dt * 10f)
                        wz[k] *= (1f - dt * 10f)
                        state[k] = ON_TRAY
                    }
                }

                // 桌面边界兜底：不让碎片飞出太远，弹回桌面范围内
                val maxR = 0.48f
                if (kotlin.math.abs(px[k]) > maxR) { px[k] = px[k].coerceIn(-maxR, maxR); vx[k] = -vx[k] * 0.5f }
                if (kotlin.math.abs(pz[k]) > maxR * 0.8f) { pz[k] = pz[k].coerceIn(-maxR * 0.8f, maxR * 0.8f); vz[k] = -vz[k] * 0.5f }
            }
        }

        // 写入蜡壳顶点与顶点色
        val outPos = mesh.positions
        val outNorm = mesh.normals
        val outCol = mesh.colors
        val sc = soft.pos
        val sn = soft.normal
        val sCol = topo.shellBaseColor
        val bFac = topo.boundaryFactor
        val thick = 0.0014f + spec.waxLayers * 0.00035f

        for (k in 0..K - 1) {
            val st = state[k]
            val vs = topo.cellVertStart[k]
            val vc = topo.cellVertCount[k]
            when (st) {
                INTACT, CRACKED -> {
                    val dmg = damage[k]
                    val crack = min(1f, dmg * 1.4f)
                    val popOut = if (st == CRACKED) crack * 0.0028f else dmg * 0.0015f
                    val cellDark = 1f - crack * 0.10f
                    val oxDir = topo.cellOutwardDir[k * 3]
                    val oyDir = topo.cellOutwardDir[k * 3 + 1]
                    val ozDir = topo.cellOutwardDir[k * 3 + 2]
                    for (i in 0 until vc) {
                        val si = vs + i
                        val si3 = si * 3
                        val bv = topo.shellBaseVert[si]
                        val bv3 = bv * 3
                        val nx = sn[bv3]; val ny = sn[bv3 + 1]; val nz = sn[bv3 + 2]
                        outPos[si3] = sc[bv3] + nx * thick + (nx + oxDir * 0.5f) * popOut
                        outPos[si3 + 1] = sc[bv3 + 1] + ny * thick + (ny + oyDir * 0.5f) * popOut
                        outPos[si3 + 2] = sc[bv3 + 2] + nz * thick + (nz + ozDir * 0.5f) * popOut
                        outNorm[si3] = nx; outNorm[si3 + 1] = ny; outNorm[si3 + 2] = nz
                        // 裂纹黑线：边界因子越大（越靠近格子边界），颜色压得越暗，像真实裂纹的阴影
                        val shade = (1f - bFac[si] * crack * 0.82f) * cellDark
                        outCol[si3] = sCol[si3] * shade
                        outCol[si3 + 1] = sCol[si3 + 1] * shade
                        outCol[si3 + 2] = sCol[si3 + 2] * shade
                    }
                }

                EMBEDDED -> {
                    // 嵌进软芯里：跟着软体表面走，像嵌在凝胶里的脆片
                    for (i in 0 until vc) {
                        val si = vs + i
                        val si3 = si * 3
                        val bv = topo.shellBaseVert[si]
                        val bv3 = bv * 3
                        val nx = sn[bv3]; val ny = sn[bv3 + 1]; val nz = sn[bv3 + 2]
                        outPos[si3] = sc[bv3] * 0.985f + nx * 0.0006f + topo.shellOffset[si3] * 0.35f
                        outPos[si3 + 1] = sc[bv3 + 1] * 0.985f + ny * 0.0006f + topo.shellOffset[si3 + 1] * 0.35f
                        outPos[si3 + 2] = sc[bv3 + 2] * 0.985f + nz * 0.0006f + topo.shellOffset[si3 + 2] * 0.35f
                        outNorm[si3] = nx; outNorm[si3 + 1] = ny; outNorm[si3 + 2] = nz
                        outCol[si3] = sCol[si3] * 0.95f
                        outCol[si3 + 1] = sCol[si3 + 1] * 0.95f
                        outCol[si3 + 2] = sCol[si3 + 2] * 0.95f
                    }
                }

                else -> {
                    // DETACHED / ON_TRAY：用刚体位姿（位置 + 旋转矩阵 + 缩放）摆放碎片
                    val m = k * 9
                    val m00 = rotM[m]; val m01 = rotM[m + 1]; val m02 = rotM[m + 2]
                    val m10 = rotM[m + 3]; val m11 = rotM[m + 4]; val m12 = rotM[m + 5]
                    val m20 = rotM[m + 6]; val m21 = rotM[m + 7]; val m22 = rotM[m + 8]
                    val cx = px[k]; val cy = py[k]; val cz = pz[k]
                    val sxz = scaleXZ[k]; val sy = scaleY[k]
                    for (i in 0 until vc) {
                        val si = vs + i
                        val si3 = si * 3
                        val ox = shellOffset[si3] * sxz
                        val oy = shellOffset[si3 + 1] * sy
                        val oz = shellOffset[si3 + 2] * sxz
                        outPos[si3] = cx + m00 * ox + m01 * oy + m02 * oz
                        outPos[si3 + 1] = cy + m10 * ox + m11 * oy + m12 * oz
                        outPos[si3 + 2] = cz + m20 * ox + m21 * oy + m22 * oz

                        val bv = topo.shellBaseVert[si]
                        val bv3 = bv * 3
                        val nx = sn[bv3]; val ny = sn[bv3 + 1]; val nz = sn[bv3 + 2]
                        var rnx = m00 * nx + m01 * ny + m02 * nz
                        var rny = m10 * nx + m11 * ny + m12 * nz
                        var rnz = m20 * nx + m21 * ny + m22 * nz
                        val nl = sqrt(rnx * rnx + rny * rny + rnz * rnz).coerceAtLeast(1e-5f)
                        rnx /= nl; rny /= nl; rnz /= nl
                        outNorm[si3] = rnx; outNorm[si3 + 1] = rny; outNorm[si3 + 2] = rnz
                        outCol[si3] = sCol[si3]
                        outCol[si3 + 1] = sCol[si3 + 1]
                        outCol[si3 + 2] = sCol[si3 + 2]
                    }
                }
            }
        }
        mesh.uploadVertices()
    }

    private fun rebuildAllRotMatrices() {
        for (k in 0 until topo.cellCount) writeQuatMatrix(k)
    }

    private fun writeQuatMatrix(k: Int) {
        val x = qx[k]; val y = qy[k]; val z = qz[k]; val w = qw[k]
        val m = k * 9
        rotM[m] = 1f - 2f * (y * y + z * z)
        rotM[m + 1] = 2f * (x * y - w * z)
        rotM[m + 2] = 2f * (x * z + w * y)
        rotM[m + 3] = 2f * (x * y + w * z)
        rotM[m + 4] = 1f - 2f * (x * x + z * z)
        rotM[m + 5] = 2f * (y * z - w * x)
        rotM[m + 6] = 2f * (x * z - w * y)
        rotM[m + 7] = 2f * (y * z + w * x)
        rotM[m + 8] = 1f - 2f * (x * x + y * y)
    }
}
