package com.example.squishywonderland.p7f3a9c2e.game.mesh

import com.example.squishywonderland.p7f3a9c2e.game.model.ShapeKind
import com.example.squishywonderland.p7f3a9c2e.game.model.ToppingKind
import com.example.squishywonderland.p7f3a9c2e.game.model.ToySpec
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 形状几何生成器：负责把“单位球方向”映射成各种捏捏乐的三维轮廓，并切分出 Voronoi 蜡壳碎块。
 *
 * 新手理解：
 * - 软芯（内馅）用一张共享顶点的封闭网格（basePositions / baseIndices），捏的时候整体连续变形。
 * - 蜡壳把表面三角形按“距离哪个种子点最近”分给约 160 个 Voronoi 小格子（cell）。
 *   每个格子的顶点独立存一份，所以格子裂开飞出去时不会把旁边的蜡皮拉变形（这正是真实脆壳的效果）。
 */
data class ShellTopology(
    val basePositions: FloatArray,      // 软芯静止位置 (baseCount * 3)
    val baseDirs: FloatArray,           // 软芯单位球方向 (baseCount * 3)
    val baseNormals: FloatArray,        // 软芯静止法线 (baseCount * 3)
    val baseIndices: IntArray,          // 软芯三角形索引（始终不变）
    val shellBaseVert: IntArray,        // 每个壳顶点对应的 base 顶点编号
    val shellCell: IntArray,            // 每个壳顶点属于哪个 cell (0..cellCount-1)
    val shellOffset: FloatArray,        // 每个壳顶点相对所属 cell 质心的偏移 (shellCount * 3)
    val shellBaseColor: FloatArray,     // 每个壳顶点的静止蜡壳颜色 RGB (shellCount * 3)
    val boundaryFactor: FloatArray,     // 每个壳顶点处在“格子边界”上的程度 0..1（用来画裂纹黑线）
    val cellVertStart: IntArray,        // cell k 的顶点在壳顶点数组里的起始下标
    val cellVertCount: IntArray,        // cell k 的顶点个数
    val cellTriStart: IntArray,         // cell k 的三角形在壳索引数组里的起始位置
    val cellTriIndexCount: IntArray,    // cell k 的三角形索引个数
    val cellCentroid: FloatArray,       // cell k 静止质心 (cellCount * 3)
    val cellOutwardDir: FloatArray,     // cell k 外法方向 (cellCount * 3)
    val cellRestR: FloatArray,          // cell k 的特征半径（用来估计碎块大小）
    val allShellIndices: IntArray,      // 所有 cell 的三角形索引拼接（按 cell 顺序排列）
    val cellCount: Int,
    val shellCount: Int,
    val baseCount: Int,
)

object ShapeGeometry {

    /** 立方体球细分网格数（每个面 N*N 个小四边形，N=20 时约 2402 个顶点、4800 个三角形，既圆润又流畅）。 */
    private const val N = 20

    /** 蜡壳格子的默认数量（约 160 块，碎片大小适中，二次碾碎很爽）。 */
    const val DEFAULT_CELL_COUNT = 164

    /**
     * 把单位方向向量 u 映射为某种外形的局部坐标（单位：米，原点在捏捏乐中心）。
     */
    fun shapePoint(shape: ShapeKind, ux: Float, uy: Float, uz: Float, spec: ToySpec): Vector3 {
        val rx = spec.rx
        val ry = spec.ry
        val rz = spec.rz
        return when (shape) {
            ShapeKind.SPHERE -> Vector3(ux * rx, uy * ry, uz * rz)

            ShapeKind.EGG -> {
                // 蛋形：上面略尖（uy>0 半径缩小），下面圆胖
                val taper = 1f - 0.20f * uy
                Vector3(ux * rx * taper, uy * ry, uz * rz * taper)
            }

            ShapeKind.MANGO -> {
                // 芒果形：微微弯曲、一头略尖
                val taper = 1f - 0.16f * uy
                val bend = 0.16f * (uy * uy - 0.35f)
                Vector3((ux * taper + bend) * rx, uy * ry, ux * 0f + uz * rz * taper)
            }

            ShapeKind.BURGER -> {
                // 汉堡顶层面包：上半部分圆穹顶，底部压平像切开的面包底面
                val y = if (uy >= 0f) uy * ry else uy * ry * 0.24f
                val wide = 1f + 0.06f * (1f - abs(uy))
                Vector3(ux * rx * wide, y, uz * rz * wide)
            }

            ShapeKind.PAW -> {
                // 猫爪肉垫：圆角胖方块感
                val px = signPow(ux, 0.78f) * rx
                val py = signPow(uy, 0.85f) * ry
                val pz = signPow(uz, 0.82f) * rz * (1f - 0.08f * ux)
                Vector3(px, py, pz)
            }

            ShapeKind.TOAST -> superellipsoid(ux, uy, uz, rx, ry, rz, 4.4f)

            ShapeKind.DISC -> superellipsoid(ux, uy, uz, rx, ry, rz, 3.3f)

            ShapeKind.MUG -> {
                // 马克杯杯身：接近圆柱，底部圆润一点
                val taper = 0.92f + 0.08f * ((uy + 1f) * 0.5f)
                val bottomRound = if (uy < -0.8f) (uy + 1f) / 0.2f else 1f
                Vector3(ux * rx * taper, uy * ry, uz * rz * taper * (0.85f + 0.15f * bottomRound))
            }

            ShapeKind.CONE -> {
                // 胡萝卜：上面粗、下面尖尖圆头（沿高度 uy 控制半径）
                val t = ((uy + 1f) * 0.5f).coerceIn(0f, 1f)
                val rProfile = (0.10f + 0.90f * t.pow(0.78f)) * rx
                val cap = if (t < 0.14f) sin((t / 0.14f) * 1.5708f) else 1f
                val rr = rProfile * cap
                val horiz = sqrt(ux * ux + uz * uz)
                if (horiz < 1e-5f) Vector3(0f, uy * ry, 0f)
                else Vector3(ux / horiz * rr, uy * ry, uz / horiz * rr)
            }

            ShapeKind.APPLE -> {
                // 苹果：顶部果柄凹陷 + 底部微凹 + 5 条浅浅的果棱
                val theta = atan2(uz, ux)
                val dimpleTop = 0.16f * exp(-(uy - 1f) * (uy - 1f) / 0.035f)
                val dimpleBot = 0.11f * exp(-(uy + 1f) * (uy + 1f) / 0.035f)
                val rib = 1f + 0.028f * cos(5f * theta) * (1f - uy * uy)
                Vector3(ux * rx * rib, uy * ry * (1f - dimpleTop - dimpleBot) - dimpleTop * ry * 0.35f, uz * rz * rib)
            }

            ShapeKind.GINGER -> {
                // 姜饼人：用极坐标角度构造“头、双臂、双腿”的轮廓半径，再沿 Z 方向拉厚成饼干体
                val horiz = sqrt(ux * ux + uy * uy).coerceAtLeast(1e-4f)
                val phi = atan2(uy, ux) // -PI..PI
                val r2d = gingerRadius(phi)
                val scaleXY = r2d * (0.45f + 0.55f * horiz) / 0.85f
                val px = cos(phi) * ux * 0f + (ux / horiz) * rx * r2d * (0.35f + 0.65f * horiz)
                val py = (uy / horiz) * ry * r2d * (0.35f + 0.65f * horiz)
                val pz = uz * rz * 0.92f * (0.65f + 0.35f * horiz)
                Vector3(if (scaleXY.isFinite()) px else 0f, if (py.isFinite()) py else 0f, pz)
            }
        }
    }

    /** 姜饼人二维轮廓半径函数（在角度 phi 上做若干高斯凸起：头在 90°，手在 ±18°/162°，脚在 -48°/-132°）。 */
    private fun gingerRadius(phi: Float): Float {
        fun g(centerDeg: Float, width: Float, amp: Float): Float {
            var d = Math.toDegrees((phi - centerDeg * Math.PI.toFloat() / 180f).toDouble()).toFloat()
            while (d > 180f) d -= 360f
            while (d < -180f) d += 360f
            val x = d / width
            return amp * exp(-x * x)
        }
        val head = g(90f, 23f, 0.34f)
        val armL = g(160f, 16f, 0.36f)
        val armR = g(20f, 16f, 0.36f)
        val legL = g(-128f, 17f, 0.42f)
        val legR = g(-52f, 17f, 0.42f)
        val waistIndent = -g(180f, 15f, 0.12f) - g(0f, 15f, 0.12f) - g(-90f, 22f, 0.20f)
        return (0.66f + head + armL + armR + legL + legR + waistIndent).coerceIn(0.36f, 1.15f)
    }

    private fun superellipsoid(ux: Float, uy: Float, uz: Float, rx: Float, ry: Float, rz: Float, p: Float): Vector3 {
        val denom = (abs(ux).pow(p) + abs(uy).pow(p) + abs(uz).pow(p)).pow(1f / p)
        if (denom < 1e-5f) return Vector3.ZERO
        return Vector3(ux / denom * rx, uy / denom * ry, uz / denom * rz)
    }

    private fun signPow(v: Float, e: Float): Float {
        return if (v < 0f) -((-v).pow(e)) else v.pow(e)
    }

    /** 把单位方向规范化为长度 1。 */
    private fun normalize3(x: Float, y: Float, z: Float): FloatArray {
        val l = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-8f)
        return floatArrayOf(x / l, y / l, z / l)
    }

    /**
     * 构建完整的软芯网格拓扑 + Voronoi 蜡壳拓扑。
     * 只需在切换玩具时执行一次，平时每帧只更新顶点缓冲。
     */
    fun buildTopology(spec: ToySpec, cellTarget: Int = DEFAULT_CELL_COUNT): ShellTopology {
        // ---------- 1. 生成立方体球并去重（按三维坐标精确相等去重） ----------
        val vertMap = HashMap<Triple<Float, Float, Float>, Int>()
        val dirList = ArrayList<FloatArray>()
        val indexList = ArrayList<Int>()

        // 6 个面的轴向定义：(originAxis, uAxis, vAxis, 法向符号)
        val faces = arrayOf(
            floatArrayOf(1f, 0f, 0f),   // +X
            floatArrayOf(-1f, 0f, 0f),  // -X
            floatArrayOf(0f, 1f, 0f),   // +Y
            floatArrayOf(0f, -1f, 0f),  // -Y
            floatArrayOf(0f, 0f, 1f),   // +Z
            floatArrayOf(0f, 0f, -1f),  // -Z
        )

        for (face in 0 until 6) {
            val grid = Array(N + 1) { IntArray(N + 1) }
            for (j in 0..N) {
                for (i in 0..N) {
                    val u = -1f + 2f * i / N
                    val v = -1f + 2f * j / N
                    // 立方体坐标
                    val cx: Float
                    val cy: Float
                    val cz: Float
                    when (face) {
                        0 -> { cx = 1f; cy = v; cz = -u }
                        1 -> { cx = -1f; cy = v; cz = u }
                        2 -> { cx = u; cy = 1f; cz = -v }
                        3 -> { cx = u; cy = -1f; cz = v }
                        4 -> { cx = u; cy = v; cz = 1f }
                        else -> { cx = -u; cy = v; cz = -1f }
                    }
                    val key = Triple(cx, cy, cz)
                    var idx = vertMap[key]
                    if (idx == null) {
                        val n = normalize3(cx, cy, cz)
                        idx = dirList.size
                        vertMap[key] = idx
                        dirList.add(n)
                    }
                    grid[j][i] = idx
                }
            }
            for (j in 0 until N) {
                for (i in 0 until N) {
                    val a = grid[j][i]
                    val b = grid[j][i + 1]
                    val c = grid[j + 1][i + 1]
                    val d = grid[j + 1][i]
                    // 检查绕序：保证三角形法线朝外（沿平均方向）
                    val ax = dirList[a][0]; val ay = dirList[a][1]; val az = dirList[a][2]
                    val bx = dirList[b][0]; val by = dirList[b][1]; val bz = dirList[b][2]
                    val cx2 = dirList[c][0]; val cy2 = dirList[c][1]; val cz2 = dirList[c][2]
                    val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
                    val e2x = cx2 - ax; val e2y = cy2 - ay; val e2z = cz2 - az
                    val nx = e1y * e2z - e1z * e2y
                    val ny = e1z * e2x - e1x * e2z
                    val nz = e1x * e2y - e1y * e2x
                    val dotOut = nx * ax + ny * ay + nz * az
                    if (dotOut >= 0f) {
                        indexList.add(a); indexList.add(b); indexList.add(c)
                        indexList.add(a); indexList.add(c); indexList.add(d)
                    } else {
                        indexList.add(a); indexList.add(c); indexList.add(b)
                        indexList.add(a); indexList.add(d); indexList.add(c)
                    }
                }
            }
        }

        val baseCount = dirList.size
        val baseDirs = FloatArray(baseCount * 3)
        val basePositions = FloatArray(baseCount * 3)
        for (i in 0 until baseCount) {
            val d = dirList[i]
            baseDirs[i * 3] = d[0]; baseDirs[i * 3 + 1] = d[1]; baseDirs[i * 3 + 2] = d[2]
            val p = shapePoint(spec.shape, d[0], d[1], d[2], spec)
            basePositions[i * 3] = p.x
            basePositions[i * 3 + 1] = p.y
            basePositions[i * 3 + 2] = p.z
        }
        val baseIndices = indexList.toIntArray()
        val baseNormals = computeSmoothNormals(basePositions, baseIndices, baseCount)

        // ---------- 2. 生成 Fibonacci 球面种子（均匀散布 + 少量伪随机扰动让碎块更自然） ----------
        val K = cellTarget.coerceIn(40, 240)
        val seedPos = FloatArray(K * 3)
        val goldenAngle = (Math.PI * (3.0 - sqrt(5.0))).toFloat()
        for (k in 0 until K) {
            val y = 1f - 2f * (k + 0.5f) / K
            val r = sqrt(max(0f, 1f - y * y))
            val theta = goldenAngle * k
            var sx = cos(theta) * r
            var sz = sin(theta) * r
            var sy = y
            // 轻微确定性扰动，避免死板规则多边形
            sx += (hash01(k * 31 + 7) - 0.5f) * 0.06f
            sy += (hash01(k * 17 + 3) - 0.5f) * 0.06f
            sz += (hash01(k * 13 + 11) - 0.5f) * 0.06f
            val n = normalize3(sx, sy, sz)
            val p = shapePoint(spec.shape, n[0], n[1], n[2], spec)
            seedPos[k * 3] = p.x; seedPos[k * 3 + 1] = p.y; seedPos[k * 3 + 2] = p.z
        }

        // ---------- 3. 每个三角形归到最近的种子 cell ----------
        val triCount = baseIndices.size / 3
        val triCell = IntArray(triCount)
        val cellTriLists = Array(K) { ArrayList<Int>() }
        for (t in 0 until triCount) {
            val a = baseIndices[t * 3]; val b = baseIndices[t * 3 + 1]; val c = baseIndices[t * 3 + 2]
            val cx = (basePositions[a * 3] + basePositions[b * 3] + basePositions[c * 3]) / 3f
            val cy = (basePositions[a * 3 + 1] + basePositions[b * 3 + 1] + basePositions[c * 3 + 1]) / 3f
            val cz = (basePositions[a * 3 + 2] + basePositions[b * 3 + 2] + basePositions[c * 3 + 2]) / 3f
            var best = 0
            var bestD = Float.MAX_VALUE
            for (k in 0 until K) {
                val dx = cx - seedPos[k * 3]
                val dy = cy - seedPos[k * 3 + 1]
                val dz = cz - seedPos[k * 3 + 2]
                val d = dx * dx + dy * dy + dz * dz
                if (d < bestD) { bestD = d; best = k }
            }
            triCell[t] = best
            cellTriLists[best].add(t)
        }

        // 统计每个 base 顶点被几个不同 cell 用到（>=2 说明在裂缝边界上）
        val cellSetPerVert = Array(baseCount) { HashSet<Int>() }
        for (t in 0 until triCount) {
            val k = triCell[t]
            cellSetPerVert[baseIndices[t * 3]].add(k)
            cellSetPerVert[baseIndices[t * 3 + 1]].add(k)
            cellSetPerVert[baseIndices[t * 3 + 2]].add(k)
        }

        // ---------- 4. 按 cell 顺序拼装去重后的壳顶点与壳索引 ----------
        val shellBaseList = ArrayList<Int>()
        val shellCellList = ArrayList<Int>()
        val shellIndicesList = ArrayList<Int>()
        val cellVertStart = IntArray(K)
        val cellVertCount = IntArray(K)
        val cellTriStart = IntArray(K)
        val cellTriIndexCount = IntArray(K)

        for (k in 0..K - 1) {
            cellVertStart[k] = shellBaseList.size
            cellTriStart[k] = shellIndicesList.size
            val localMap = HashMap<Int, Int>() // baseVert -> cell 内局部顶点编号
            val localVerts = ArrayList<Int>()
            for (t in cellTriLists[k]) {
                for (corner in 0..2) {
                    val bv = baseIndices[t * 3 + corner]
                    var lv = localMap[bv]
                    if (lv == null) {
                        lv = localVerts.size
                        localMap[bv] = lv
                        localVerts.add(bv)
                        shellBaseList.add(bv)
                        shellCellList.add(k)
                    }
                    shellIndicesList.add(cellVertStart[k] + lv)
                }
            }
            cellVertCount[k] = localVerts.size
            cellTriIndexCount[k] = shellIndicesList.size - cellTriStart[k]
        }

        val shellCount = shellBaseList.size
        val shellBaseVert = IntArray(shellCount) { shellBaseList[it] }
        val shellCell = IntArray(shellCount) { shellCellList[it] }
        val shellOffset = FloatArray(shellCount * 3)
        val shellBaseColor = FloatArray(shellCount * 3)
        val boundaryFactor = FloatArray(shellCount)
        val cellCentroid = FloatArray(K * 3)
        val cellOutwardDir = FloatArray(K * 3)
        val cellRestR = FloatArray(K)

        for (k in 0 until K) {
            val vs = cellVertStart[k]
            val vc = cellVertCount[k]
            var mx = 0f; var my = 0f; var mz = 0f
            for (i in 0 until vc) {
                val bv = shellBaseVert[vs + i]
                mx += basePositions[bv * 3]; my += basePositions[bv * 3 + 1]; mz += basePositions[bv * 3 + 2]
            }
            if (vc > 0) { mx /= vc; my /= vc; mz /= vc }
            cellCentroid[k * 3] = mx; cellCentroid[k * 3 + 1] = my; cellCentroid[k * 3 + 2] = mz
            val n = normalize3(mx, my, mz)
            cellOutwardDir[k * 3] = n[0]; cellOutwardDir[k * 3 + 1] = n[1]; cellOutwardDir[k * 3 + 2] = n[2]
            var maxR = 0.01f
            for (i in 0 until vc) {
                val idx = vs + i
                val bv = shellBaseVert[idx]
                val ox = basePositions[bv * 3] - mx
                val oy = basePositions[bv * 3 + 1] - my
                val oz = basePositions[bv * 3 + 2] - mz
                shellOffset[idx * 3] = ox; shellOffset[idx * 3 + 1] = oy; shellOffset[idx * 3 + 2] = oz
                val rr = sqrt(ox * ox + oy * oy + oz * oz)
                if (rr > maxR) maxR = rr
                val share = cellSetPerVert[bv].size
                boundaryFactor[idx] = if (share >= 2) 1f else 0f
            }
            cellRestR[k] = maxR
        }

        // 生成蜡壳颜色（含渐变、大理石纹、表面糖粒/芝麻/金箔等装饰）
        fillShellColors(spec, shellCount, shellBaseVert, basePositions, baseNormals, shellBaseColor)

        return ShellTopology(
            basePositions = basePositions,
            baseDirs = baseDirs,
            baseNormals = baseNormals,
            baseIndices = baseIndices,
            shellBaseVert = shellBaseVert,
            shellCell = shellCell,
            shellOffset = shellOffset,
            shellBaseColor = shellBaseColor,
            boundaryFactor = boundaryFactor,
            cellVertStart = cellVertStart,
            cellVertCount = cellVertCount,
            cellTriStart = cellTriStart,
            cellTriIndexCount = cellTriIndexCount,
            cellCentroid = cellCentroid,
            cellOutwardDir = cellOutwardDir,
            cellRestR = cellRestR,
            allShellIndices = shellIndicesList.toIntArray(),
            cellCount = K,
            shellCount = shellCount,
            baseCount = baseCount,
        )
    }

    /** 计算平滑顶点法线（同时用径向方向兜底校验方向，保证法线始终朝外）。 */
    fun computeSmoothNormals(pos: FloatArray, indices: IntArray, vertCount: Int): FloatArray {
        val n = FloatArray(vertCount * 3)
        computeSmoothNormalsInto(pos, indices, vertCount, n)
        return n
    }

    /** 零内存分配版本：把平滑法线直接写入 out 数组。 */
    fun computeSmoothNormalsInto(pos: FloatArray, indices: IntArray, vertCount: Int, n: FloatArray) {
        java.util.Arrays.fill(n, 0f)
        val tCount = indices.size / 3
        for (t in 0 until tCount) {
            val a = indices[t * 3]; val b = indices[t * 3 + 1]; val c = indices[t * 3 + 2]
            val ax = pos[a * 3]; val ay = pos[a * 3 + 1]; val az = pos[a * 3 + 2]
            val e1x = pos[b * 3] - ax; val e1y = pos[b * 3 + 1] - ay; val e1z = pos[b * 3 + 2] - az
            val e2x = pos[c * 3] - ax; val e2y = pos[c * 3 + 1] - ay; val e2z = pos[c * 3 + 2] - az
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            n[a * 3] += nx; n[a * 3 + 1] += ny; n[a * 3 + 2] += nz
            n[b * 3] += nx; n[b * 3 + 1] += ny; n[b * 3 + 2] += nz
            n[c * 3] += nx; n[c * 3 + 1] += ny; n[c * 3 + 2] += nz
        }
        for (i in 0 until vertCount) {
            var x = n[i * 3]; var y = n[i * 3 + 1]; var z = n[i * 3 + 2]
            val len = sqrt(x * x + y * y + z * z)
            if (len < 1e-8f) {
                x = pos[i * 3]; y = pos[i * 3 + 1]; z = pos[i * 3 + 2]
                val l2 = sqrt(x * x + y * y + z * z).coerceAtLeast(1e-6f)
                n[i * 3] = x / l2; n[i * 3 + 1] = y / l2; n[i * 3 + 2] = z / l2
            } else {
                // 校验：若平均法线与径向方向相反，则翻转（防御极端压扁时翻面）
                val rx = pos[i * 3]; val ry = pos[i * 3 + 1]; val rz = pos[i * 3 + 2]
                val rLen = sqrt(rx * rx + ry * ry + rz * rz).coerceAtLeast(1e-6f)
                val dot = (x * rx + y * ry + z * rz) / rLen
                val sign = if (dot < -0.2f) -1f else 1f
                n[i * 3] = x / len * sign; n[i * 3 + 1] = y / len * sign; n[i * 3 + 2] = z / len * sign
            }
        }
    }

    /** 给蜡壳顶点填基础色 + 渐变 + 顶部装饰（芝麻/椰蓉/金箔/糖针/斑点）。 */
    private fun fillShellColors(
        spec: ToySpec,
        shellCount: Int,
        shellBaseVert: IntArray,
        basePositions: FloatArray,
        baseNormals: FloatArray,
        out: FloatArray,
    ) {
        val c1 = spec.shellColor
        val c2 = spec.shellColor2
        val cx = spec.coreColor
        val cx2 = spec.coreColor2
        val accentR: Float; val accentG: Float; val accentB: Float
        when (spec.topping) {
            ToppingKind.SESAME -> { accentR = 0.98f; accentG = 0.94f; accentB = 0.80f }
            ToppingKind.SALT -> { accentR = 1f; accentG = 1f; accentB = 1f }
            ToppingKind.COCO -> { accentR = 1f; accentG = 0.99f; accentB = 0.97f }
            ToppingKind.SUGAR -> { accentR = 1f; accentG = 0.35f; accentB = 0.55f }
            ToppingKind.GOLD -> { accentR = 0.95f; accentG = 0.72f; accentB = 0.16f }
            ToppingKind.SPECKLE -> { accentR = c2.r; accentG = c2.g; accentB = c2.b }
            ToppingKind.NONE -> { accentR = 1f; accentG = 1f; accentB = 1f }
        }
        for (i in 0..shellCount - 1) {
            val bv = shellBaseVert[i]
            val px = basePositions[bv * 3]
            val py = basePositions[bv * 3 + 1]
            val pz = basePositions[bv * 3 + 2]
            // 纵向渐变 + 腮红晕染感
            val ty = ((py / spec.ry) * 0.5f + 0.5f).coerceIn(0f, 1f)
            var t = (1f - ty) * 0.55f
            if (spec.shape == ShapeKind.SPHERE && spec.shellHex != spec.shellHex2) {
                // 球类做局部腮红渐变（水蜜桃、草莓等）
                val blush = max(0f, (px / spec.rx) * 0.7f + (pz / spec.rz) * 0.5f)
                t = max(t, blush * 0.7f)
            }
            var r = c1.r + (c2.r - c1.r) * t
            var g = c1.g + (c2.g - c1.g) * t
            var b = c1.b + (c2.b - c1.b) * t

            // 大理石纹玩具让壳上也有淡淡混色纹理
            if (spec.filling.name == "MARBLE") {
                val wave = sin(px * 95f + sin(py * 80f + pz * 60f) * 2.5f) * 0.5f + 0.5f
                val m = wave * wave * 0.75f
                r = r + (cx.r - r) * m; g = g + (cx.g - g) * m; b = b + (cx.b - b) * m
            }

            // 确定性哈希撒装饰碎屑（约 2.5% 的顶点形成小斑点）
            val h = hash01(bv * 7919 + spec.id * 131)
            val h2 = hash01(bv * 104729 + 17)
            val density = when (spec.topping) {
                ToppingKind.GOLD -> 0.045f
                ToppingKind.SUGAR -> 0.05f
                ToppingKind.SESAME -> 0.035f
                ToppingKind.COCO -> 0.08f
                ToppingKind.SPECKLE -> 0.06f
                ToppingKind.SALT -> 0.05f
                ToppingKind.NONE -> 0f
            }
            if (h < density) {
                var ar = accentR; var ag = accentG; var ab = accentB
                if (spec.topping == ToppingKind.SUGAR) {
                    val pick = (h2 * 3f).toInt()
                    if (pick == 0) { ar = 1f; ag = 0.25f; ab = 0.4f }
                    else if (pick == 1) { ar = 0.2f; ag = 0.75f; ab = 1f }
                    else { ar = 1f; ag = 0.85f; ab = 0.15f }
                }
                // 碎屑对比度：金箔用亮色，斑点用副色
                r = ar; g = ag; b = ab
            }
            out[i * 3] = r; out[i * 3 + 1] = g; out[i * 3 + 2] = b
        }
    }

    private fun hash01(n: Int): Float {
        var x = n * 0x27d4eb2d
        x = x xor (x ushr 15)
        x *= 0x85ebca6b.toInt()
        x = x xor (x ushr 13)
        return (x and 0x00FFFFFF) / 16777216f
    }
}
