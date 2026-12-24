package com.example.squishywonderland.p7f3a9c2e.game.sim

import com.example.squishywonderland.p7f3a9c2e.game.mesh.ShapeGeometry
import com.example.squishywonderland.p7f3a9c2e.game.mesh.ShellTopology
import com.example.squishywonderland.p7f3a9c2e.game.model.FillKind
import com.example.squishywonderland.p7f3a9c2e.game.model.TempMode
import com.example.squishywonderland.p7f3a9c2e.game.model.ToySpec
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 软体软芯模拟器（解析式目标形变 + 弹簧阻尼趋近 + 塑性残留 + 体积守恒鼓包）。
 *
 * 为什么这样做而不是纯粒子物理？
 * - 手游/VR 端每帧算几千个粒子的碰撞又慢又容易穿模；
 * - 真实捏捏乐手感 = 【局部按压凹陷】+【捏压方向压缩 + 垂直方向鼓胀（体积守恒）】+【慢回弹】+【史莱姆留印】。
 * 用解析公式算出“目标位置”，再用弹簧阻尼去追目标位置，就能又稳又逼真地模拟回弹和果冻颤动感。
 */
class SoftBodySim(
    var spec: ToySpec,
    var topo: ShellTopology,
) {

    /** 外部施加的作用类型。 */
    enum class ContactKind { POKE, PINCH, GRASP, PEEL, STRETCH }

    /** 一次手指/手势作用描述（坐标都在玩具局部空间，单位：米）。 */
    data class Contact(
        val kind: ContactKind,
        val px: Float, val py: Float, val pz: Float,       // 主接触点
        val qx: Float = 0f, val qy: Float = 0f, val qz: Float = 0f, // 第二接触点（捏捏时的大拇指位置）或方向向量
        val depth: Float,       // 按压/拉扯强度（0..0.06 米量级）
        val radius: Float,      // 作用半径（米）
    )

    val pos = FloatArray(topo.baseCount * 3)
    val vel = FloatArray(topo.baseCount * 3)
    val normal = FloatArray(topo.baseCount * 3)
    private val plastic = FloatArray(topo.baseCount * 3)
    private val coreColors = FloatArray(topo.baseCount * 3)

    /** 当前捏合力度（0..1），用于爆浆溢出和手感震动反馈。 */
    var kneadEnergy: Float = 0f
        private set

    /** 大理石/流心混色相位，揉捏得越多颜色转得越厉害。 */
    var marblePhase: Float = 0f
        private set

    /** 累计形变程度（0..1），供 UI 显示“捏爆程度”。 */
    var deformAmount: Float = 0f
        private set

    init {
        reset()
    }

    fun updateSpec(newSpec: ToySpec, newTopo: ShellTopology) {
        spec = newSpec
        topo = newTopo
        reset()
    }

    /** 复原到一个崭新的捏捏乐。 */
    fun reset() {
        val t = topo
        System.arraycopy(t.basePositions, 0, pos, 0, pos.size)
        vel.fill(0f)
        plastic.fill(0f)
        kneadEnergy = 0f
        deformAmount = 0f
        fillCoreColors(0f)
    }

    /**
     * 推进一步软体物理。
     * @param dt 帧间隔（秒，钳制在 0.001..0.033 防止卡顿后爆炸）
     * @param contacts 当前所有作用在软体上的力（手势或鼠标/射线拖拽）
     * @param temp 冰箱温度档位（影响软硬度与回弹快慢）
     */
    fun step(dtRaw: Float, contacts: List<Contact>, temp: TempMode) {
        val dt = dtRaw.coerceIn(0.001f, 0.033f)
        val s = spec
        val t = topo
        val n = t.baseCount
        val rest = t.basePositions
        val dirs = t.baseDirs

        // 1. 汇总全局挤压比例（捏两侧 / 满把握压会让整体横向压扁、纵向鼓起来，体积近似守恒）
        var globalSqueezeY = 0f
        var globalSqueezeX = 0f
        var globalSqueezeZ = 0f
        var activity = 0f
        for (c in contacts) {
            val mag = c.depth
            when (c.kind) {
                ContactKind.GRASP -> {
                    globalSqueezeY += mag * 0.55f
                    globalSqueezeX += mag * 0.55f
                    globalSqueezeZ += mag * 0.55f
                    activity += mag * 14f
                }
                ContactKind.PINCH -> {
                    globalSqueezeY += mag * 0.32f
                    globalSqueezeX += mag * 0.38f
                    globalSqueezeZ += mag * 0.38f
                    activity += mag * 12f
                }
                ContactKind.STRETCH, ContactKind.PEEL -> {
                    // 拉伸时整体变窄（泊松效应）
                    globalSqueezeX -= mag * 0.12f
                    globalSqueezeZ -= mag * 0.12f
                    activity += mag * 10f
                }
                ContactKind.POKE -> {
                    activity += mag * 8f
                }
            }
        }
        kneadEnergy = kneadEnergy * (1f - dt * 4f) + min(1f, activity) * dt * 4f
        marblePhase += dt * (0.15f + kneadEnergy * 6f) * if (s.filling == FillKind.MARBLE || s.filling == FillKind.SYRUP) 1f else 0.3f

        // 回弹刚度与阻尼：rebound 越小回弹越慢（史莱姆 0.35~0.5），温度也会改变手感
        val reboundFactor = s.rebound * temp.reboundMul
        val stiffness = (28f + reboundFactor * 55f).coerceIn(16f, 120f)
        val damping = (5.5f + (1.2f - min(1f, s.plasticity * 2f)) * 3.5f).coerceIn(4f, 14f)
        val plasticRate = s.plasticity * 3.2f
        val plasticRecover = (0.35f - s.plasticity * 0.55f).coerceAtLeast(0.02f)

        val maxSquashY = s.ry * 0.62f
        var maxDisp = 0f
        val maxAllowDisp = max(s.rx, max(s.ry, s.rz)) * 1.15f

        for (i in 0 until n) {
            val i3 = i * 3
            val rx = rest[i3]
            val ry = rest[i3 + 1]
            val rz = rest[i3 + 2]

            // 目标位置从静止位置出发
            var tx = rx + plastic[i3]
            var ty = ry + plastic[i3 + 1]
            var tz = rz + plastic[i3 + 2]

            // 全局体积守恒鼓包：Y 方向压扁 -> X/Z 方向鼓起 1/sqrt(1-c)
            val sy = (1f - globalSqueezeY).coerceIn(0.42f, 1.5f)
            val sxz = (1f - globalSqueezeX).coerceIn(0.5f, 1.8f)
            val sxz2 = (1f - globalSqueezeZ).coerceIn(0.5f, 1.8f)
            tx *= sxz / sqrt(sy)
            ty *= sy
            tz *= sxz2 / sqrt(sy)

            // 各接触点的局部作用
            for (c in contacts) {
                val dx = rx - c.px
                val dy = ry - c.py
                val dz = rz - c.pz
                val d2 = dx * dx + dy * dy + dz * dz
                val r = c.radius.coerceAtLeast(0.01f)
                val fall = exp(-d2 / (r * r)) // 高斯衰减，边缘过渡柔和
                when (c.kind) {
                    ContactKind.POKE -> {
                        // c.q 存的是按压方向单位向量：沿接触方向往里按
                        val push = c.depth * fall
                        tx += c.qx * push
                        ty += c.qy * push
                        tz += c.qz * push
                    }
                    ContactKind.PINCH -> {
                        // 向两个指尖中点收拢 + 沿切线方向轻微滑移
                        val mx = (c.px + c.qx) * 0.5f
                        val my = (c.py + c.qy) * 0.5f
                        val mz = (c.pz + c.qz) * 0.5f
                        val pull = c.depth * 0.85f * fall
                        val vx = mx - rx; val vy = my - ry; val vz = mz - rz
                        val vl = sqrt(vx * vx + vy * vy + vz * vz).coerceAtLeast(1e-4f)
                        tx += vx / vl * pull
                        ty += vy / vl * pull
                        tz += vz / vl * pull
                    }
                    ContactKind.GRASP -> {
                        // 满把握压：所有顶点往中心收
                        val pull = c.depth * 0.75f * (0.35f + fall)
                        tx -= (rx / s.rx) * pull * s.rx
                        ty -= (ry / s.ry) * pull * s.ry
                        tz -= (rz / s.rz) * pull * s.rz
                    }
                    ContactKind.STRETCH, ContactKind.PEEL -> {
                        // 朝拖拽方向拉丝（越靠近接触点拉得越长）
                        val pull = c.depth * fall * s.stretch
                        tx += c.qx * pull
                        ty += c.qy * pull
                        tz += c.qz * pull
                    }
                }
            }

            // 防穿底：软芯最低不低于中心下方 ry*0.95（允许压扁变薄但不无限穿模）
            ty = max(ty, -s.ry * 0.95f)

            // 弹簧阻尼积分
            val ax = (tx - pos[i3]) * stiffness - vel[i3] * damping
            val ay = (ty - pos[i3 + 1]) * stiffness - vel[i3 + 1] * damping
            val az = (tz - pos[i3 + 2]) * stiffness - vel[i3 + 2] * damping
            vel[i3] += ax * dt; vel[i3 + 1] += ay * dt; vel[i3 + 2] += az * dt
            pos[i3] += vel[i3] * dt
            pos[i3 + 1] += vel[i3 + 1] * dt
            pos[i3 + 2] += vel[i3 + 2] * dt

            // 塑性蠕变：形变越大、plasticity 越高，留下的“印子”越明显
            val ex = pos[i3] - rx - plastic[i3]
            val ey = pos[i3 + 1] - ry - plastic[i3 + 1]
            val ez = pos[i3 + 2] - rz - plastic[i3 + 2]
            plastic[i3] = (plastic[i3] + ex * plasticRate * dt) * (1f - plasticRecover * dt)
            plastic[i3 + 1] = (plastic[i3 + 1] + ey * plasticRate * dt) * (1f - plasticRecover * dt)
            plastic[i3 + 2] = (plastic[i3 + 2] + ez * plasticRate * dt) * (1f - plasticRecover * dt)

            val totalDx = pos[i3] - rx
            val totalDy = pos[i3 + 1] - ry
            val totalDz = pos[i3 + 2] - rz
            val disp = sqrt(totalDx * totalDx + totalDy * totalDy + totalDz * totalDz)
            if (disp > maxDisp) maxDisp = disp
            if (disp > maxAllowDisp) {
                val scale = maxAllowDisp / disp
                pos[i3] = rx + totalDx * scale
                pos[i3 + 1] = ry + totalDy * scale
                pos[i3 + 2] = rz + totalDz * scale
            }
        }

        // 防止整体压得太扁失去形状
        for (i in 0 until n) {
            val y = pos[i * 3 + 1]
            if (y < -maxSquashY) pos[i * 3 + 1] = y * 0.7f + (-maxSquashY) * 0.3f
        }

        deformAmount = (maxDisp / (max(s.rx, max(s.ry, s.rz)) * 0.45f)).coerceIn(0f, 1f)
        ShapeGeometry.computeSmoothNormalsInto(pos, t.baseIndices, n, normal)
        fillCoreColors(marblePhase)
    }

    /** 当前软芯顶点颜色（存到 coreColors 供渲染层写入顶点色）。 */
    private val exposedCoreColors = FloatArray(topo.baseCount * 3)

    fun coreColors(): FloatArray {
        fillCoreColors(marblePhase)
        return coreColors
    }

    /** 内馅颜色填充：蛋黄油渐变、芒果爆浆颗粒、珍珠黑糖、大理石混色旋涡、气泡亮斑。 */
    private fun fillCoreColors(phase: Float) {
        val s = spec
        val rest = topo.basePositions
        val c1 = s.coreColor
        val c2 = s.coreColor2
        for (i in 0 until topo.baseCount) {
            val x = rest[i * 3] / s.rx
            val y = rest[i * 3 + 1] / s.ry
            val z = rest[i * 3 + 2] / s.rz
            var t: Float
            when (s.filling) {
                FillKind.MARBLE -> {
                    // 揉捏旋涡：相位随位置旋转产生大理石混色条带
                    val swirl = sin(x * 5.2f + y * 3.5f + sin(z * 4.4f + phase) * 2.6f + phase)
                    t = ((swirl * 0.5f + 0.5f) * 0.85f + 0.1f).coerceIn(0f, 1f)
                }
                FillKind.BURST, FillKind.SYRUP -> {
                    val mott = sin(x * 18f + z * 13f) * sin(y * 17f - phase * 0.5f)
                    t = (0.25f + mott * 0.25f).coerceIn(0f, 1f)
                }
                FillKind.YOLK_OIL -> {
                    val glow = 1f - (x * x + z * z) * 0.6f
                    t = (0.2f + (1f - glow) * 0.6f).coerceIn(0f, 1f)
                }
                FillKind.PEARL -> {
                    // 黑糖奶茶底色 + 深色波霸圆斑
                    val cellX = ((x * 5.5f) % 1f) - 0.5f
                    val cellY = ((y * 5.5f) % 1f) - 0.5f
                    val cellZ = ((z * 5.5f) % 1f) - 0.5f
                    val r2 = cellX * cellX + cellY * cellY + cellZ * cellZ
                    t = if (r2 < 0.11f) 1f else 0f
                }
                FillKind.BUBBLE -> {
                    val b = sin(x * 28f) * sin(y * 25f + 1f) * sin(z * 24f)
                    t = if (b > 0.62f) 0.85f else 0.15f
                }
                FillKind.GEL -> {
                    t = ((y + 1f) * 0.22f).coerceIn(0f, 0.5f)
                }
            }
            coreColors[i * 3] = c1.r + (c2.r - c1.r) * t
            coreColors[i * 3 + 1] = c1.g + (c2.g - c1.g) * t
            coreColors[i * 3 + 2] = c1.b + (c2.b - c1.b) * t
        }
    }

    /** 在局部空间射线/点投影：把外部点吸附到当前软芯表面附近（用来判断手指碰到了哪里）。 */
    fun closestSurfacePoint(px: Float, py: Float, pz: Float): Vector3 {
        val s = spec
        // 先投影回椭球方向再取当前变形后对应方向的位置
        val dx = px / s.rx; val dy = py / s.ry; val dz = pz / s.rz
        val len = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
        val ux = dx / len; val uy = dy / len; val uz = dz / len
        // 在静止方向里找最接近的几个顶点做加权平均
        var bestIdx = 0
        var bestDot = -2f
        val dirs = topo.baseDirs
        for (i in 0 until topo.baseCount) {
            val dot = dirs[i * 3] * ux + dirs[i * 3 + 1] * uy + dirs[i * 3 + 2] * uz
            if (dot > bestDot) { bestDot = dot; bestIdx = i }
        }
        return Vector3(pos[bestIdx * 3], pos[bestIdx * 3 + 1], pos[bestIdx * 3 + 2])
    }
}
