package com.example.squishywonderland.p7f3a9c2e.game

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.squishywonderland.p7f3a9c2e.game.audio.SoundManager
import com.example.squishywonderland.p7f3a9c2e.game.mesh.DynamicSoftMesh
import com.example.squishywonderland.p7f3a9c2e.game.mesh.ShapeGeometry
import com.example.squishywonderland.p7f3a9c2e.game.model.FillKind
import com.example.squishywonderland.p7f3a9c2e.game.model.ShapeKind
import com.example.squishywonderland.p7f3a9c2e.game.model.TempMode
import com.example.squishywonderland.p7f3a9c2e.game.model.ToolMode
import com.example.squishywonderland.p7f3a9c2e.game.model.PlacementMode
import com.example.squishywonderland.p7f3a9c2e.game.model.ToppingKind
import com.example.squishywonderland.p7f3a9c2e.game.model.ToyCatalog
import com.example.squishywonderland.p7f3a9c2e.game.model.ToySpec
import com.example.squishywonderland.p7f3a9c2e.game.model.TrayMaterial
import com.example.squishywonderland.p7f3a9c2e.game.sim.GooSim
import com.example.squishywonderland.p7f3a9c2e.game.sim.SoftBodySim
import com.example.squishywonderland.p7f3a9c2e.game.sim.WaxShellSim
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.PointLightComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingProvider
import com.pico.spatial.tracking.eye.EyeTrackingProvider
import com.pico.spatial.tracking.hmd.HMDTrackingProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * 捏捏乐 3D 场景主引擎（挂在 SpatialView 的 3D 内容根节点下）。
 *
 * 一个引擎对象包含：
 * - 1 块可更换材质托盘 + 圣诞小摆件 + 飘雪（全部叠在彩色透视画面上）；
 * - 当前这只捏捏乐：软芯动态网格 + Voronoi 蜡壳动态网格 + 细节装饰（肉饼/芝麻肉球/杯柄/果柄）；
 * - 三套模拟器：SoftBodySim（软体变形回弹）、WaxShellSim（碎裂/飞行/托盘二次碾碎）、GooSim（爆浆流动）；
 * - 手势识别（HandTrackingProvider：戳、双指捏拉、满把攥、横向剥壳、托盘碾碎）
 *   与 SpatialUI 射线手势（点击/拖动：模拟器与无手势权限时一样能完整玩）；
 * - 立体声 ASMR 音效 + 八音盒圣诞 BGM。
 */
class SquishyEngine(private val context: Context) {

    companion object {
        const val TAG = "SquishyEngine"
        const val HAND_PERMISSION = "com.picovr.permission.HAND_TRACKING"
        const val EYE_PERMISSION = "com.picovr.permission.EYE_TRACKING"
    }

    // ==================== Compose 可观察 UI 状态（约 10Hz 刷新一次，避免界面频繁重组） ====================
    var currentToyId by mutableIntStateOf(30)
    var categoryFilterName by mutableStateOf("ALL")
    var toolMode by mutableStateOf(ToolMode.FREE)
    var tempMode by mutableStateOf(TempMode.ROOM)
    var trayMaterial by mutableStateOf(TrayMaterial.CERAMIC)
    var placementMode by mutableStateOf(PlacementMode.AUTO)
        private set
    var eyeTrackingActive by mutableStateOf(false)
        private set
    var eyePermissionGranted by mutableStateOf(false)
        private set
    var brokenPercent by mutableIntStateOf(0)
    var looseShards by mutableIntStateOf(0)
    var crushScore by mutableIntStateOf(0)
    var soundOn by mutableStateOf(true)
    var bgmOn by mutableStateOf(false)
    var snowOn by mutableStateOf(true)
    var decorOn by mutableStateOf(true)
    var handTrackingActive by mutableStateOf(false)
    var lastHandCount by mutableIntStateOf(0)
    var lastGestureText by mutableStateOf("还没检测到手部，点按/拖拽捏捏乐也能玩")
    var eventBanner by mutableStateOf("圣诞限定「平安果」已上桌：捏碎脆壳，再碾碎托盘上的碎片吧！")
    var diyOpen by mutableStateOf(false)
    var diyCoreIdx by mutableIntStateOf(0)
    var diyWaxIdx by mutableIntStateOf(1)
    var diyLayers by mutableIntStateOf(2)
    var diyToppingName by mutableStateOf(ToppingKind.GOLD.name)
    var diyToyName by mutableStateOf("我的圣诞特调捏捏")

    var activeSpec by mutableStateOf(ToyCatalog.byId(30))
        private set
    val currentSpec: ToySpec get() = activeSpec

    // ==================== 场景实体与资源 ====================
    private var content: SpatialViewContent? = null
    private lateinit var appContext: Context
    lateinit var sound: SoundManager
        private set

    /** gameRoot 原点 = 玩具中心（局部坐标原点在捏捏乐中心，方便计算变形与碎片落盘）。 */
    private val gameRoot = Entity()
    private val ambienceRoot = Entity()
    private var trayEntity: ModelEntity? = null
    private val trayRimGroup = Entity()
    private val decorGroup = Entity()
    private val deformDecorGroup = Entity() // 跟着玩具一起被压扁/鼓胀的小配件（肉饼、猫爪肉球、杯柄等）
    private var coreEntity: ModelEntity? = null
    private var shellEntity: ModelEntity? = null

    private var coreMat: PhysicallyBasedMaterial? = null
    private var shellMat: PhysicallyBasedMaterial? = null

    private var coreMeshRes: DynamicSoftMesh? = null
    private var shellMeshRes: DynamicSoftMesh? = null
    private var softSim: SoftBodySim? = null
    private var waxSim: WaxShellSim? = null
    private var gooSim: GooSim? = null

    // 共享基础 Mesh（复用给托盘、小摆件、灯装饰、雪花，减少内存占用）
    private val unitSphereMesh: MeshResource by lazy { MeshResource.createSphere(1f) }
    private val unitBoxMesh: MeshResource by lazy { MeshResource.createBox(Vector3(1f, 1f, 1f), 0.06f) }
    private val unitConeMesh: MeshResource by lazy { MeshResource.createCone(1f, 1f) }
    private val unitCylMesh: MeshResource by lazy { MeshResource.createCylinder(1f, 1f) }
    private val snowEntities = ArrayList<ModelEntity>()
    private val snowSeeds = FloatArray(60)

    // 托盘/摆件材质
    private val ceramicTrayMat by lazy { pbr("#F8F6F2", 0.22f, 0.0f) }
    private val woodTrayMat by lazy { pbr("#6B3E26", 0.55f, 0.0f) }
    private val siliconeTrayMat by lazy { pbr("#A8D8EA", 0.62f, 0.0f) }

    // 手势与追踪
    private var handProvider: HandTrackingProvider? = null
    private var eyeProvider: EyeTrackingProvider? = null
    private var eyePermRetryTimer = 0f
    private var handVisualsReady = false
    private val fingerMarkers = ArrayList<Entity>()
    private var gazeDotEntity: Entity? = null
    private val prevPalmLocal = arrayOfNulls<Vector3>(2)
    private val prevPinchLocal = arrayOfNulls<Vector3>(2)
    private val wasPinching = BooleanArray(2)
    private val handPeelCooldown = FloatArray(2)
    private var peakDeform = 0f
    private var reboundSoundCooldown = 0f
    private var hmdProvider: HMDTrackingProvider? = null
    private var trackingStarted = false
    private var handPermRetryTimer = 0f
    private var scope: CoroutineScope? = null
    @Volatile private var disposed = false

    private var lastTimeNs = 0L
    private var uiAccum = 0f
    private var crushCooldown = 0f
    private var pokeSoundCooldown = 0f
    private var burstCheckTimer = 0f
    private var squishSoundTimer = 0f
    private var reburstTriggered = false
    private var placedOnce = false
    private var recenterPending = false
    private var anchorContainerPos: Vector3? = null

    // 鼠标/射线拖拽回退状态（在玩具局部空间）
    private var pointerDown = false
    private var pointerIsTray = false
    private var pointerStartLocal = Vector3.ZERO
    private var pointerCurLocal = Vector3.ZERO
    private var pointerAccumLocal = Vector3.ZERO
    private var pointerIdleSec = 0f

    // DIY 临时规格缓存（把当前玩具改成 DIY 配方）
    private var diyBaseShape: ShapeKind = ShapeKind.EGG

    // 托盘上表面在 gameRoot 局部空间的 Y
    private val trayLocalY: Float get() = -(currentSpec.ry + 0.017f)

    /**
     * 在 SpatialView.initial 回调里调用（主线程 suspend）。
     */
    fun attach(c: SpatialViewContent) {
        if (disposed) return
        content = c
        appContext = context.applicationContext
        sound = SoundManager(appContext)

        // 1. 添加灯光（彩色透视 VST 下环境不会自动照亮虚拟物，必须自带灯光才好看）
        val dirLight = Entity()
        dirLight.setParent(gameRoot)
        dirLight.components[TransformComponent::class.java]?.apply {
            position = Vector3(0.2f, 0.5f, 0.4f)
            quaternion = Quat(Vector3(1f, 0f, 0f), -0.95f) * Quat(Vector3(0f, 1f, 0f), 0.35f)
        }
        dirLight.components.set(DirectionalLightComponent(Color4(1f, 0.96f, 0.88f, 1f), 2100f, false))

        val warmFill = Entity()
        warmFill.setParent(gameRoot)
        warmFill.components[TransformComponent::class.java]?.position = Vector3(0.28f, 0.24f, 0.26f)
        warmFill.components.set(PointLightComponent(Color4(1f, 0.88f, 0.74f, 1f), 950f, 2.5f))

        val coolFill = Entity()
        coolFill.setParent(gameRoot)
        coolFill.components[TransformComponent::class.java]?.position = Vector3(-0.32f, 0.18f, 0.2f)
        coolFill.components.set(PointLightComponent(Color4(0.82f, 0.9f, 1f, 1f), 620f, 2.5f))

        // 2. 组装根节点
        gameRoot.components.set(TransformComponent(Vector3(0f, 0f, 0f), Quat.identity(), Vector3(1f, 1f, 1f)))
        c.addEntity(gameRoot)
        ambienceRoot.setParent(gameRoot)

        // 3. 静态场景（托盘 + 边框 + 圣诞装饰 + 雪花）
        buildTrayAndRims()
        buildChristmasDecor()
        buildSnow()

        // 4. 液体系统（挂在 gameRoot 下，和碎片同一局部坐标系）
        gooSim = GooSim(gameRoot)

        // 5. 加载初始捏捏乐（默认第 30 款「圣诞平安果」，贴合圣诞主题）
        spawnToy(currentToyId)

        // 6. 初始先放一个默认相对位置，等拿到头部位姿后自动摆到用户正前方
        gameRoot.components[TransformComponent::class.java]?.position = Vector3(0f, 1.12f, -0.52f)

        startTracking()
        startLoop()
        Log.i(TAG, "SquishyEngine attached successfully")
    }

    // ==================== 场景搭建辅助函数 ====================

    private fun pbr(hex: String, roughness: Float, metallic: Float): PhysicallyBasedMaterial {
        val c = Color4.fromSRGBHex(hex)
        return PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(c.red, c.green, c.blue, 1f))
            setRoughness(roughness)
            setMetallic(metallic)
        }
    }

    fun changePlacementMode(mode: PlacementMode) {
        placementMode = mode
        if (mode == PlacementMode.FLOAT) requestRecenter()
        lastGestureText = when (mode) {
            PlacementMode.AUTO -> "智能跟手：伸手入镜玩具自动落入手心，双手时左手托右手捏"
            PlacementMode.LEFT -> "左手托举：左手掌心托起玩具，右手捏揉"
            PlacementMode.RIGHT -> "右手托举：右手掌心托起玩具，左手捏揉"
            PlacementMode.FLOAT -> "悬浮摆放：玩具停在身前托盘位，可用捏合/点按互动"
        }
    }

    /** 创建指尖触点光球与眼动注视光点（Unlit 自发光材质，在彩色透视背景上也醒目清晰）。 */
    private fun ensureHandVisuals() {
        if (handVisualsReady) return
        handVisualsReady = true
        val leftMat = UnlitMaterial.create().apply { setBaseColor(Color4.fromSRGBHex("#FFD166")) }
        val rightMat = UnlitMaterial.create().apply { setBaseColor(Color4.fromSRGBHex("#FF6B9D")) }
        for (hi in 0..1) {
            val mat = if (hi == 0) leftMat else rightMat
            for (k in 0 until 5) {
                val e = ModelEntity(unitSphereMesh, mat)
                e.setParent(gameRoot)
                e.components[TransformComponent::class.java]?.scaleVector = Vector3(0.0045f, 0.0045f, 0.0045f)
                e.enabled = false
                fingerMarkers.add(e)
            }
        }
        val gazeMat = UnlitMaterial.create().apply { setBaseColor(Color4.fromSRGBHex("#7CF5FF")) }
        val gd = ModelEntity(unitSphereMesh, gazeMat)
        gd.setParent(gameRoot)
        gd.components[TransformComponent::class.java]?.scaleVector = Vector3(0.007f, 0.007f, 0.007f)
        gd.enabled = false
        gazeDotEntity = gd
    }

    private fun vscale(v: Vector3, k: Float) = Vector3(v.x * k, v.y * k, v.z * k)

    private fun midPosX(p: Vector3): Float = p.x

    private fun pinchStrengthLocal(pose: HandPose, pinch: com.pico.spatial.tracking.hand.HandPinch?): Float {
        val pv = if (pinch != null && pinch.isReady) pinch.pinchValue else 0f
        val a = pose[HandJoint.Index.THUMB_TIP].position
        val b = pose[HandJoint.Index.INDEX_TIP].position
        val d = (a - b).length()
        val distP = ((0.048f - d) / 0.03f).coerceIn(0f, 1f)
        return maxOf(pv, distP)
    }

    private fun makePrimitive(mesh: MeshResource, mat: PhysicallyBasedMaterial, parent: Entity, pos: Vector3, scale: Vector3, pitchDeg: Float = 0f, yawDeg: Float = 0f): ModelEntity {
        val e = ModelEntity(mesh, mat)
        e.setParent(parent)
        val t = e.components[TransformComponent::class.java] ?: TransformComponent().also { e.components.set(it) }
        t.position = pos
        t.scaleVector = scale
        if (pitchDeg != 0f || yawDeg != 0f) {
            t.quaternion = Quat(Vector3(0f, 1f, 0f), Math.toRadians(yawDeg.toDouble()).toFloat()) *
                Quat(Vector3(1f, 0f, 0f), Math.toRadians(pitchDeg.toDouble()).toFloat())
        }
        return e
    }

    private fun buildTrayAndRims() {
        val ty = trayLocalY
        // 托盘主体：0.62m 宽、0.46m 深、2.4cm 厚（圆角盒），顶面刚好在 trayLocalY
        val tray = ModelEntity(unitBoxMesh, ceramicTrayMat)
        tray.setParent(gameRoot)
        val t = tray.components[TransformComponent::class.java] ?: TransformComponent().also { tray.components.set(it) }
        t.position = Vector3(0f, ty - 0.012f, 0f)
        t.scaleVector = Vector3(0.62f, 0.024f, 0.46f)
        tray.components.set(CollisionComponent(listOf(ShapeResource.createBox(Vector3(0.62f, 0.024f, 0.46f))), PhysicsMaterialResource(0.4f, 0.5f, 0.2f)))
        tray.components.set(InteractableComponent())
        trayEntity = tray

        trayRimGroup.setParent(gameRoot)
        rebuildTrayRims()
    }

    private fun rebuildTrayRims() {
        trayRimGroup.removeAllChildren()
        val ty = trayLocalY
        val mat = currentTrayPbr()
        // 四边托盘挡边（碎壳和流心被挡在盘子里，看起来更真实）
        val rimH = 0.022f
        val rimT = 0.014f
        makePrimitive(unitBoxMesh, mat, trayRimGroup, Vector3(0f, ty + rimH * 0.4f, -0.225f), Vector3(0.62f, rimH, rimT))
        makePrimitive(unitBoxMesh, mat, trayRimGroup, Vector3(0f, ty + rimH * 0.4f, 0.225f), Vector3(0.62f, rimH, rimT))
        makePrimitive(unitBoxMesh, mat, trayRimGroup, Vector3(-0.305f, ty + rimH * 0.4f, 0f), Vector3(rimT, rimH, 0.45f))
        makePrimitive(unitBoxMesh, mat, trayRimGroup, Vector3(0.305f, ty + rimH * 0.4f, 0f), Vector3(rimT, rimH, 0.45f))
    }

    private fun currentTrayPbr(): PhysicallyBasedMaterial = when (trayMaterial) {
        TrayMaterial.CERAMIC -> ceramicTrayMat
        TrayMaterial.WOOD -> woodTrayMat
        TrayMaterial.SILICONE -> siliconeTrayMat
    }

    private fun buildChristmasDecor() {
        decorGroup.setParent(gameRoot)
        val green1 = pbr("#1F7A43", 0.6f, 0f)
        val green2 = pbr("#2E9B52", 0.6f, 0f)
        val trunkMat = pbr("#6A3B1E", 0.7f, 0f)
        val goldMat = pbr("#FFC93C", 0.25f, 0.5f)
        val redMat = pbr("#D81E2C", 0.25f, 0.1f)
        val whiteMat = pbr("#FFF8EE", 0.45f, 0f)
        val pinkMat = pbr("#FF6E8A", 0.3f, 0f)

        val ty = trayLocalY
        // 两颗小圣诞树（摆在托盘后角，不挡中间的捏捏乐）
        buildMiniTree(Vector3(-0.245f, ty, -0.165f), 0.075f, green1, green2, trunkMat, goldMat, redMat)
        buildMiniTree(Vector3(0.245f, ty, -0.17f), 0.062f, green2, green1, trunkMat, goldMat, pinkMat)

        // 小礼物盒（盒体 + 十字丝带）
        buildGift(Vector3(-0.18f, ty, -0.18f), Vector3(0.045f, 0.04f, 0.045f), redMat, goldMat)
        buildGift(Vector3(0.185f, ty, -0.185f), Vector3(0.038f, 0.05f, 0.038f), pbr("#2B6CB0", 0.4f, 0f), whiteMat)
        buildGift(Vector3(-0.21f, ty, -0.12f), Vector3(0.03f, 0.028f, 0.03f), pinkMat, goldMat)
    }

    private fun buildMiniTree(base: Vector3, h: Float, m1: PhysicallyBasedMaterial, m2: PhysicallyBasedMaterial, trunk: PhysicallyBasedMaterial, gold: PhysicallyBasedMaterial, bauble: PhysicallyBasedMaterial) {
        makePrimitive(unitCylMesh, trunk, decorGroup, Vector3(base.x, base.y + h * 0.1f, base.z), Vector3(h * 0.22f, h * 0.2f, h * 0.22f))
        makePrimitive(unitConeMesh, m1, decorGroup, Vector3(base.x, base.y + h * 0.34f, base.z), Vector3(h * 1.05f, h * 0.45f, h * 1.05f))
        makePrimitive(unitConeMesh, m2, decorGroup, Vector3(base.x, base.y + h * 0.55f, base.z), Vector3(h * 0.8f, h * 0.4f, h * 0.8f))
        makePrimitive(unitConeMesh, m1, decorGroup, Vector3(base.x, base.y + h * 0.76f, base.z), Vector3(h * 0.55f, h * 0.36f, h * 0.55f))
        makePrimitive(unitSphereMesh, gold, decorGroup, Vector3(base.x, base.y + h * 0.98f, base.z), Vector3(h * 0.16f, h * 0.2f, h * 0.16f))
        for (i in 0 until 5) {
            val a = i * 1.2566f
            val r = h * 0.34f
            makePrimitive(unitSphereMesh, bauble, decorGroup, Vector3(base.x + cos(a) * r, base.y + h * 0.34f, base.z + sin(a) * r), Vector3(h * 0.09f, h * 0.09f, h * 0.09f))
        }
    }

    private fun buildGift(base: Vector3, size: Vector3, boxMat: PhysicallyBasedMaterial, ribbon: PhysicallyBasedMaterial) {
        val cy = base.y + size.y * 0.5f
        makePrimitive(unitBoxMesh, boxMat, decorGroup, Vector3(base.x, cy, base.z), size)
        makePrimitive(unitBoxMesh, ribbon, decorGroup, Vector3(base.x, cy, base.z), Vector3(size.x * 0.2f, size.y * 1.05f, size.z * 1.05f))
        makePrimitive(unitBoxMesh, ribbon, decorGroup, Vector3(base.x, cy, base.z), Vector3(size.x * 1.05f, size.y * 1.05f, size.z * 0.2f))
        makePrimitive(unitSphereMesh, ribbon, decorGroup, Vector3(base.x, base.y + size.y * 1.1f, base.z), Vector3(size.x * 0.45f, size.y * 0.3f, size.x * 0.3f))
    }

    private fun buildSnow() {
        val snowMat = pbr("#FFFFFF", 0.35f, 0f).apply { setEmissiveColor(Color4(0.12f, 0.13f, 0.15f, 1f)) }
        for (i in 0 until 60) {
            snowSeeds[i] = i * 37.17f
            val e = makePrimitive(unitSphereMesh, snowMat, ambienceRoot, Vector3(0f, 0f, 0f), Vector3(0.0032f, 0.0032f, 0.0032f))
            snowEntities.add(e)
        }
    }

    /** 设置外壳碰撞体（射线点击/拖拽的目标）。 */
    private fun rebuildToyCollider() {
        val s = currentSpec
        val core = coreEntity ?: return
        core.components.remove(CollisionComponent::class.java)
        core.components.set(
            CollisionComponent(
                listOf(ShapeResource.createSphere(max(s.rx, max(s.ry, s.rz)) * 1.12f)),
                PhysicsMaterialResource(0.2f, 0.8f, 0.1f),
            )
        )
        core.components.set(InteractableComponent())
    }

    /** 销毁当前捏捏乐并生成指定 ID 的新玩具。 */
    fun spawnToy(id: Int) {
        val spec = ToyCatalog.byId(id)
        activeSpec = spec
        currentToyId = spec.id
        diyBaseShape = spec.shape
        spawnToyBySpec(spec)
        eventBanner = "已换上「${spec.name}」：${spec.desc}"
    }

    private fun wireSimCallbacks(wax: WaxShellSim) {
        wax.onCellDetach = { cell, pos, burstForce ->
            val pan = (pos.x / 0.22f).coerceIn(-1f, 1f)
            sound.playCrack(pan, min(1.3f, burstForce))
            // 每块壳脱落都有几率带出内馅流心！爆浆填馅掉出来更多
            val spec = currentSpec
            val isBurstFill = spec.filling == FillKind.BURST || spec.filling == FillKind.YOLK_OIL || spec.filling == FillKind.SYRUP || spec.filling == FillKind.PEARL || spec.filling == FillKind.BUBBLE
            if (isBurstFill && random.nextFloat() < 0.55f) {
                gooSim?.burst(pos, spec.filling, spec.coreColor, spec.coreColor2, count = if (burstForce > 1.4f) 16 else 8, force = min(2.2f, burstForce * 0.7f))
            }
        }
        wax.onShardBounce = { mat, x, impact, onTray ->
            sound.playBounce(mat, (x / 0.25f).coerceIn(-1f, 1f), impact)
        }
        wax.onCrush = { count, x ->
            sound.play(CRUSH_ID, pan = (x / 0.25f).coerceIn(-1f, 1f), volume = min(1f, 0.55f + count * 0.05f), pitch = 0.95f, pitchJitter = 0.14f, minIntervalMs = 65)
            crushScore = wax.crushScore
            lastGestureText = "碾碎 $count 片碎壳！+${count * 10} 解压积分"
        }
    }

    private val CRUSH_ID: Int get() = SoundManager.CRUSH
    private val random = Random(System.nanoTime())

    /** 给不同造型加上专属小配件（汉堡夹层、猫爪肉垫、杯柄、果柄等）。 */
    private fun buildToyDetails(spec: ToySpec) {
        deformDecorGroup.setParent(gameRoot)
        deformDecorGroup.components[TransformComponent::class.java]?.apply {
            position = Vector3.ZERO
            scaleVector = Vector3.ONE
        }
        when (spec.shape) {
            ShapeKind.BURGER -> {
                // 面包壳下面是：番茄、芝士、肉饼、生菜、底面包，随玩具一起被压扁
                val pattyMat = pbr(if (spec.id == 10) "#4A2113" else "#6B311B", 0.58f, 0f)
                val cheeseMat = pbr("#FFC93C", 0.32f, 0f)
                val tomatoMat = pbr("#E5322D", 0.28f, 0f)
                val lettuceMat = pbr("#65B741", 0.5f, 0f)
                val bunBottomMat = pbr("#E8A44F", 0.45f, 0f)
                // createCylinder(1f, 1f) 的底面直径为 2，因此缩放取直径的一半（spec.rx * 0.95 ≈ 直径 1.9*rx）
                val baseY = -spec.ry * 0.82f
                makePrimitive(unitCylMesh, bunBottomMat, deformDecorGroup, Vector3(0f, baseY - 0.012f, 0f), Vector3(spec.rx * 0.96f, 0.012f, spec.rz * 0.96f))
                makePrimitive(unitCylMesh, pattyMat, deformDecorGroup, Vector3(0f, baseY - 0.002f, 0f), Vector3(spec.rx * 0.98f, 0.013f, spec.rz * 0.98f))
                makePrimitive(unitBoxMesh, cheeseMat, deformDecorGroup, Vector3(0f, baseY + 0.007f, 0f), Vector3(spec.rx * 0.92f, 0.0035f, spec.rz * 0.92f), yawDeg = 24f)
                makePrimitive(unitCylMesh, tomatoMat, deformDecorGroup, Vector3(0f, baseY + 0.012f, 0f), Vector3(spec.rx * 0.84f, 0.006f, spec.rz * 0.84f))
                makePrimitive(unitCylMesh, lettuceMat, deformDecorGroup, Vector3(0f, baseY + 0.016f, 0f), Vector3(spec.rx * 0.96f, 0.004f, spec.rz * 0.96f))
                if (spec.id == 10) {
                    makePrimitive(unitCylMesh, pattyMat, deformDecorGroup, Vector3(0f, baseY + 0.004f, 0f), Vector3(spec.rx * 0.96f, 0.012f, spec.rz * 0.96f))
                }
            }
            ShapeKind.PAW -> {
                // 粉色肉垫（掌心大椭圆 + 4 个小趾球），贴在朝前的软垫上
                val beanMat = pbr("#FF7FA8", 0.22f, 0f)
                val frontZ = spec.rz * 0.88f
                makePrimitive(unitSphereMesh, beanMat, deformDecorGroup, Vector3(0f, -spec.ry * 0.16f, frontZ), Vector3(spec.rx * 0.52f, spec.ry * 0.45f, 0.016f))
                val toes = arrayOf(-0.58f to 0.42f, -0.2f to 0.62f, 0.2f to 0.62f, 0.58f to 0.42f)
                for ((tx, ty) in toes) {
                    makePrimitive(unitSphereMesh, beanMat, deformDecorGroup, Vector3(tx * spec.rx, ty * spec.ry, frontZ * 0.94f), Vector3(spec.rx * 0.22f, spec.ry * 0.24f, 0.014f))
                }
            }
            ShapeKind.MUG -> {
                // 圣诞热红酒杯把（圆环 torus）
                val handleMesh = MeshResource.createTorus(spec.rx * 0.52f, spec.rx * 0.12f)
                val mat = pbr(spec.shellHex, spec.shellRoughness, 0.03f)
                val e = ModelEntity(handleMesh, mat)
                e.setParent(deformDecorGroup)
                e.components[TransformComponent::class.java]?.apply {
                    position = Vector3(spec.rx * 1.02f, -spec.ry * 0.05f, 0f)
                    scaleVector = Vector3(1f, 1f, 1f)
                    quaternion = Quat(Vector3(1f, 0f, 0f), 1.5708f) // torus 平放改立起来
                }
            }
            ShapeKind.APPLE -> {
                val stemMat = pbr("#5C361B", 0.7f, 0f)
                val leafMat = pbr("#3FA34D", 0.45f, 0f)
                makePrimitive(unitCylMesh, stemMat, deformDecorGroup, Vector3(0f, spec.ry * 0.92f, 0f), Vector3(0.008f, 0.026f, 0.008f), pitchDeg = 12f)
                makePrimitive(unitSphereMesh, leafMat, deformDecorGroup, Vector3(0.016f, spec.ry * 0.98f, 0f), Vector3(0.024f, 0.005f, 0.011f))
            }
            ShapeKind.CONE -> {
                val leafMat = pbr("#3BA34D", 0.45f, 0f)
                for (i in 0 until 4) {
                    val a = i * 1.5708f
                    makePrimitive(unitConeMesh, leafMat, deformDecorGroup, Vector3(cos(a) * 0.01f, spec.ry * 1.04f, sin(a) * 0.01f), Vector3(0.018f, 0.036f, 0.018f), pitchDeg = (cos(a) * 22f).toFloat())
                }
            }
            ShapeKind.EGG -> {
                if (spec.id == 16) {
                    // 牛油果的果核（剖面露出一颗圆木色核）
                    val pitMat = pbr("#8C522B", 0.3f, 0f)
                    makePrimitive(unitSphereMesh, pitMat, deformDecorGroup, Vector3(0f, -spec.ry * 0.15f, spec.rz * 0.82f), Vector3(0.042f, 0.042f, 0.028f))
                }
            }
            else -> {}
        }
    }

    private fun refreshDecorPositions() {
        // 摆件位置绑定在托盘四角（trayLocalY 变化时刷新）
        decorGroup.removeAllChildren()
        buildChristmasDecor()
        decorGroup.enabled = decorOn
    }

    // ==================== 外部 UI 调用的玩法接口 ====================

    fun selectToy(id: Int) {
        spawnToy(id)
    }

    fun resetToy() {
        spawnToyBySpec(activeSpec)
        eventBanner = "换了一个崭新的「${activeSpec.name}」，捏捏乐恢复如初～"
        sound.play(SoundManager.REBOUND, volume = 0.5f)
    }

    fun changeToolMode(mode: ToolMode) {
        toolMode = mode
        eventBanner = "${mode.label}：${mode.hint}"
    }

    fun setTemp(mode: TempMode) {
        tempMode = mode
        eventBanner = "温度调到「${mode.label}」：${if (mode == TempMode.FROZEN) "蜡壳更脆一捏就崩！" else if (mode == TempMode.WARM) "软芯更绵密拉丝～" else "标准室温手感"}"
        if (mode == TempMode.FROZEN) sound.play(SoundManager.BELL, volume = 0.45f, pitch = 1.35f)
    }

    fun changeTrayMaterial(mat: TrayMaterial) {
        trayMaterial = mat
        trayEntity?.let { e ->
            e.components[ModelComponent::class.java]?.materials?.set(0, currentTrayPbr())
        }
        rebuildTrayRims()
        eventBanner = "换成「${mat.label}」：碎片弹跳${if (mat == TrayMaterial.CERAMIC) "清脆高挑" else if (mat == TrayMaterial.WOOD) "温润低沉" else "软萌安静"}"
    }

    fun toggleSound(on: Boolean) {
        soundOn = on
        sound.soundEnabled = on
    }

    fun toggleBgm(on: Boolean) {
        bgmOn = sound.toggleBgm(on)
    }

    fun toggleSnow(on: Boolean) {
        snowOn = on
    }

    fun toggleDecor(on: Boolean) {
        decorOn = on
        decorGroup.enabled = on
    }

    /** 把玩具重新摆到头显正前方 50cm、舒适视线下方的位置（彩色透视下也能随手召唤到眼前）。 */
    fun requestRecenter() {
        recenterPending = true
        eventBanner = "捏捏乐已重新摆到你的正前方"
    }

    /** DIY 淋蜡工坊：把当前玩具按选好的软芯/蜡色/层数/顶料重新生成。 */
    fun applyDiy() {
        val recipe = ToyCatalog.CORE_RECIPES[diyCoreIdx.coerceIn(0, ToyCatalog.CORE_RECIPES.size - 1)]
        val waxPair = ToyCatalog.WAX_COLORS[diyWaxIdx.coerceIn(0, ToyCatalog.WAX_COLORS.size - 1)]
        val topping = runCatching { ToppingKind.valueOf(diyToppingName) }.getOrDefault(ToppingKind.GOLD)
        val custom = ToySpec(
            id = -1,
            name = diyToyName,
            desc = "DIY ${ToyCatalog.CORE_RECIPES[diyCoreIdx.coerceIn(0, ToyCatalog.CORE_RECIPES.size - 1)].name}软芯 + ${waxPair.first}蜡壳 × $diyLayers 层",
            category = currentSpec.category,
            shape = diyBaseShape,
            rx = currentSpec.rx, ry = currentSpec.ry, rz = currentSpec.rz,
            shellHex = waxPair.second, shellHex2 = waxPair.second,
            coreHex = recipe.coreHex, coreHex2 = recipe.coreHex2,
            shellRoughness = 0.26f, coreRoughness = 0.1f,
            shellOpacity = 0.95f, waxLayers = diyLayers,
            brittleness = (1.15f / (1f + (diyLayers - 2) * 0.22f)),
            rebound = 1.0f, plasticity = 0.1f, stretch = 1.4f,
            filling = recipe.filling, topping = topping,
        )
        activeSpec = custom
        spawnToyBySpec(custom)
        sound.play(SoundManager.BELL, volume = 0.8f)
        eventBanner = "DIY 完成！「$diyToyName」$diyLayers 层脆蜡已定型，开捏吧！"
    }

    /** 淋上热蜡 -> 速冻开捏：加一层蜡、速冻成冰脆口感、清脆“叮”一声。 */
    fun pourWaxAndFreeze() {
        if (diyLayers < 3) diyLayers += 1
        tempMode = TempMode.FROZEN
        applyDiy()
        eventBanner = "🔥 热蜡淋下 ×$diyLayers 层 → ❄️ 液氮速冻 -4°C！开捏！"
        sound.play(SoundManager.BELL, volume = 0.9f, pitch = 1.15f)
    }

    /** 统一的玩具构建入口：软芯网格 + 蜡壳网格 + 材质 + 配件 + 碰撞体。 */
    private fun spawnToyBySpec(spec: ToySpec) {
        coreEntity?.let { try { it.removeFromParent(); it.destroy(true) } catch (_: Throwable) {} }
        shellEntity?.let { try { it.removeFromParent(); it.destroy(true) } catch (_: Throwable) {} }
        coreEntity = null
        shellEntity = null
        deformDecorGroup.removeAllChildren()
        coreMeshRes?.release()
        shellMeshRes?.release()
        gooSim?.clear()

        val topo = ShapeGeometry.buildTopology(spec)
        val soft = SoftBodySim(spec, topo)
        val wax = WaxShellSim(topo, spec)
        softSim = soft
        waxSim = wax

        val cmesh = DynamicSoftMesh(topo.baseCount, topo.baseIndices, "core_diy")
        System.arraycopy(soft.pos, 0, cmesh.positions, 0, cmesh.positions.size)
        System.arraycopy(soft.normal, 0, cmesh.normals, 0, cmesh.normals.size)
        System.arraycopy(soft.coreColors(), 0, cmesh.colors, 0, cmesh.colors.size)
        cmesh.uploadVertices()
        coreMeshRes = cmesh

        val smesh = DynamicSoftMesh(topo.shellCount, topo.allShellIndices, "shell_diy")
        shellMeshRes = smesh

        coreMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setRoughness(spec.coreRoughness)
            setCullingMode(com.pico.spatial.core.ecs.resource.MaterialCullingMode.NONE)
        }
        shellMat = PhysicallyBasedMaterial.create(if (spec.shellOpacity < 0.98f) BlendingMode.TRANSPARENT else BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(1f, 1f, 1f, 1f))
            setRoughness(spec.shellRoughness)
            setMetallic(0.03f)
            if (spec.shellOpacity < 0.98f) setOpacity(spec.shellOpacity)
            setCullingMode(com.pico.spatial.core.ecs.resource.MaterialCullingMode.NONE)
        }
        val ce = ModelEntity(cmesh.meshResource, coreMat!!)
        ce.setParent(gameRoot)
        coreEntity = ce
        val se = ModelEntity(smesh.meshResource, shellMat!!)
        se.setParent(gameRoot)
        shellEntity = se

        ce.components.set(CollisionComponent(listOf(ShapeResource.createSphere(max(spec.rx, max(spec.ry, spec.rz)) * 1.12f)), PhysicsMaterialResource(0.2f, 0.8f, 0.1f)))
        ce.components.set(InteractableComponent())
        buildToyDetails(spec)
        wax.trayLocalY = trayLocalY
        wireSimCallbacks(wax)
        gooSim?.setTrayLocalY(trayLocalY)
        trayEntity?.components[TransformComponent::class.java]?.position = Vector3(0f, trayLocalY - 0.012f, 0f)
        rebuildTrayRims()
        refreshDecorPositions()
        reburstTriggered = false
        brokenPercent = 0
        looseShards = 0
        crushScore = 0
    }

    private data class PanelTarget(val entity: Entity, val offsetFromToy: Vector3, var enabled: Boolean)
    private val panelTargets = LinkedHashMap<String, PanelTarget>()

    /**
     * 注册 AttachmentPanel 面板：不改动它的原生父容器（AttachmentPanel 必须留在 SpatialView 的附件根节点下），
     * 而是在每帧 tick 里用容器空间换算把它的局部坐标锁到“玩具中心 + offsetFromToy”的位置。
     */
    fun placeAttachmentPanel(entity: Entity?, key: String, localOffsetFromToy: Vector3, enabled: Boolean) {
        if (entity == null) return
        panelTargets[key] = PanelTarget(entity, localOffsetFromToy, enabled)
        entity.enabled = enabled
    }

    private fun lockPanelPositions() {
        for (p in panelTargets.values) {
            if (!p.enabled) continue
            val parent = p.entity.getParent() ?: continue
            val targetInContainer = gameRoot.convertPositionTo(p.offsetFromToy, null)
            val local = parent.convertPositionFrom(targetInContainer, null)
            val cur = p.entity.components[TransformComponent::class.java]?.position
            if (cur == null || (cur - local).length() > 0.001f) {
                p.entity.components[TransformComponent::class.java]?.position = local
            }
        }
    }

    /** 把整盘碎片逐区域碾碎（右键快捷按钮）。 */
    fun crushTrayAll() {
        val wax = waxSim ?: return
        var total = 0
        for (ix in -2..2) {
            for (iz in -1..1) {
                total += wax.crushAt(ix * 0.11f, iz * 0.11f, 0.12f, 1.6f)
            }
        }
        eventBanner = if (total > 0) "💥 整盘碎壳全部碾碎！当前累计积分 ${wax.crushScore}" else "托盘上暂时没有碎片，先戳爆蜡壳再碾碎吧～"
    }

    /** 托盘一键收拢/全屏脆碎（彩蛋按钮，适合快速看爆浆效果）。 */
    fun burstDemo() {
        val soft = softSim ?: return
        val wax = waxSim ?: return
        // 模拟一记大拳头从上方砸下
        wax.applyImpact(0f, currentSpec.ry * 0.5f, 0f, 0.14f, 1.15f, TempMode.FROZEN, 0f, 0.2f, 0f)
        softContactBurst(soft)
        eventBanner = "💥 大力捏爆！脆壳飞溅，流心四溢～ 现在试试在托盘上碾碎它们！"
        sound.playCrack(0f, 1.2f)
        sound.play(SoundManager.SPLAT, volume = 0.85f)
    }

    private fun softContactBurst(soft: SoftBodySim) {
        val n = soft.topo.baseCount
        for (i in 0 until n) {
            val y = soft.pos[i * 3 + 1]
            soft.vel[i * 3] += (random.nextFloat() - 0.5f) * 0.35f
            soft.vel[i * 3 + 1] += if (y > 0f) 0.22f else -0.18f
            soft.vel[i * 3 + 2] += (random.nextFloat() - 0.5f) * 0.35f
        }
        gooSim?.burst(Vector3(0f, currentSpec.ry * 0.3f, 0f), currentSpec.filling, currentSpec.coreColor, currentSpec.coreColor2, count = 45, force = 1.9f)
    }

    /** 把托盘上的碎壳嵌回软芯（混进凝胶里继续捏）。 */
    fun embedShardsBack() {
        val wax = waxSim ?: return
        val n = wax.embedTrayShards(30)
        if (n > 0) {
            eventBanner = "✨ 把 $n 片脆壳嵌回软芯里啦！现在捏起来有“咯吱咯吱”脆壳夹心～"
            sound.play(SoundManager.SQUISH, volume = 0.7f)
        } else {
            eventBanner = "托盘上还没有碎片哦，先把蜡壳捏碎飞出来吧！"
        }
    }

    // ==================== 射线/点按/拖拽回调（HomeStage 的 Spatial 手势转发到这里） ====================

    /** 把 SpatialTapValue / SpatialDragValue 里的像素位置转换成 gameRoot 局部米坐标。 */
    fun viewPixelToToyLocal(xPx: Float, yPx: Float, zPx: Float): Vector3 {
        val c = content ?: return Vector3.ZERO
        val local = c.convertPosition(
            Vector3(xPx, yPx, zPx),
            com.pico.spatial.core.ecs.ViewCoordinateSpace.Local,
            c.localSpatialCoordinateSpace,
        )
        return gameRoot.convertPositionFrom(local, c.localSpatialCoordinateSpace.origin)
    }

    fun onSpatialTap(posLocal: Vector3, target: Entity?) {
        if (disposed) return
        val wax = waxSim ?: return
        val soft = softSim ?: return
        val s = currentSpec
        val isTrayHit = (target != null && target == trayEntity) || posLocal.y < trayLocalY + 0.035f

        if (toolMode == ToolMode.CRUSH || (isTrayHit && posLocal.y < trayLocalY + 0.045f)) {
            val n = wax.crushAt(posLocal.x, posLocal.z, 0.085f, 1.4f)
            if (n > 0) eventBanner = "在托盘上碾碎了 $n 片！积分解压 +${wax.crushScore}"
            else if (isTrayHit) {
                // 点空托盘也发出清脆托盘声，给手感反馈
                sound.playBounce(trayMaterial, (posLocal.x / 0.25f).coerceIn(-1f, 1f), 0.6f)
            }
            return
        }

        // 计算戳入方向：从玩具中心指向按压点的外法线反方向（往里戳）
        val inward = Vector3(-posLocal.x, -posLocal.y * 0.7f, -posLocal.z)
        val il = inward.length().coerceAtLeast(1e-4f)
        val nx = inward.x / il; val ny = inward.y / il; val nz = inward.z / il
        val power = if (toolMode == ToolMode.POKE) 0.95f else if (toolMode == ToolMode.GRASP) 1.1f else 0.62f
        val det = wax.applyImpact(posLocal.x, posLocal.y, posLocal.z, 0.036f, power, tempMode, nx, ny, nz)
        // 给软芯顶点一个向内的初速度 -> Q 弹果冻晃动感
        for (i in 0 until soft.topo.baseCount) {
            val i3 = i * 3
            val dx = soft.pos[i3] - posLocal.x
            val dy = soft.pos[i3 + 1] - posLocal.y
            val dz = soft.pos[i3 + 2] - posLocal.z
            val d2 = dx * dx + dy * dy + dz * dz
            val w = kotlin.math.exp(-d2 / 0.0012f)
            soft.vel[i3] += nx * 1.25f * w
            soft.vel[i3 + 1] += ny * 1.25f * w
            soft.vel[i3 + 2] += nz * 1.25f * w
        }
        val pan = (posLocal.x / 0.2f).coerceIn(-1f, 1f)
        if (det > 0) {
            gooSim?.burst(Vector3(posLocal.x + nx * 0.012f, posLocal.y + ny * 0.012f, posLocal.z + nz * 0.012f), s.filling, s.coreColor, s.coreColor2, count = 20 + det * 4, force = 1.35f)
            sound.play(SoundManager.SPLAT, pan = pan, volume = 0.85f)
            eventBanner = "咔嚓！戳裂了 $det 块蜡壳，流心爆出来了！"
        } else {
            sound.playCrack(pan, 0.5f)
            sound.playSquish(pan, 0.6f)
            val dmg = wax.brokenPercent()
            eventBanner = if (dmg > 15) "咔咔…蜡壳已经布满裂纹，再戳几下就碎！" else "咚！蛋壳出现细纹，继续戳或满把捏爆它"
        }
    }

    fun onSpatialDragStart(posLocal: Vector3, target: Entity?) {
        pointerDown = true
        pointerStartLocal = posLocal
        pointerCurLocal = posLocal
        pointerAccumLocal = Vector3.ZERO
        pointerIsTray = (target != null && target == trayEntity) || posLocal.y < trayLocalY + 0.035f
        pointerIdleSec = 0f
    }

    fun onSpatialDrag(deltaPx: Vector3, target: Entity?) {
        if (!pointerDown) return
        // 像素增量转米（约 2200 像素/米的空间缩放经验值，转换为合理手感幅度）
        val dx = deltaPx.x * 0.0011f
        val dy = -deltaPx.y * 0.0011f
        val dz = deltaPx.z * 0.0011f
        pointerCurLocal = Vector3(
            (pointerCurLocal.x + dx).coerceIn(-0.3f, 0.3f),
            (pointerCurLocal.y + dy).coerceIn(-0.2f, 0.25f),
            (pointerCurLocal.z + dz).coerceIn(-0.25f, 0.25f),
        )
        pointerAccumLocal = Vector3(pointerAccumLocal.x + dx, pointerAccumLocal.y + dy, pointerAccumLocal.z + dz)
        pointerIdleSec = 0f
    }

    fun onSpatialDragEnd() {
        pointerDown = false
        pointerAccumLocal = Vector3.ZERO
    }

    // ==================== 手势追踪与每帧主循环 ====================

    private fun startTracking() {
        try {
            val granted = appContext.checkSelfPermission(HAND_PERMISSION) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                val hp = HandTrackingProvider()
                val res = hp.start()
                handProvider = hp
                Log.i(TAG, "HandTrackingProvider started: $res")
            } else {
                Log.w(TAG, "HAND_TRACKING permission not granted yet")
                handTrackingActive = false
            }
        } catch (t: Throwable) {
            Log.w(TAG, "HandTrackingProvider start failed", t)
            handTrackingActive = false
        }
        try {
            val hmd = HMDTrackingProvider()
            hmd.start()
            hmdProvider = hmd
        } catch (t: Throwable) {
            Log.w(TAG, "HMDTrackingProvider start failed", t)
        }
        trackingStarted = true
    }

    /** 权限授予后重新启动手势追踪（UI 里请求权限的回调调用）。 */
    fun onPermissionGranted() {
        try {
            handProvider?.stop()
        } catch (_: Throwable) {}
        startTracking()
    }

    private fun startLoop() {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        s.launch {
            while (isActive && !disposed) {
                val now = System.nanoTime()
                val dt = if (lastTimeNs == 0L) 0.016f else ((now - lastTimeNs) / 1_000_000_000f).coerceIn(0.004f, 0.033f)
                lastTimeNs = now
                try {
                    tick(dt)
                } catch (t: Throwable) {
                    Log.e(TAG, "tick error", t)
                }
                delay(11L)
            }
        }
    }

    private fun tick(dt: Float) {
        val soft = softSim ?: return
        val wax = waxSim ?: return
        val cmesh = coreMeshRes ?: return
        val smesh = shellMeshRes ?: return

        // 权限弹窗稍后授予时自动补启动手势追踪
        if (handProvider == null && trackingStarted) {
            handPermRetryTimer += dt
            if (handPermRetryTimer > 1.5f) {
                handPermRetryTimer = 0f
                if (appContext.checkSelfPermission(HAND_PERMISSION) == PackageManager.PERMISSION_GRANTED) {
                    try {
                        val hp = HandTrackingProvider()
                        hp.start()
                        handProvider = hp
                        Log.i(TAG, "HandTrackingProvider auto-started after permission grant")
                    } catch (t: Throwable) {
                        Log.w(TAG, "auto start hand tracking failed", t)
                    }
                }
            }
        }

        // 眼动追踪权限授予后自动启动 EyeTrackingProvider（仅在全空间可用；模拟器无眼动硬件时静默回退）
        val eyeGranted = appContext.checkSelfPermission(EYE_PERMISSION) == PackageManager.PERMISSION_GRANTED
        eyePermissionGranted = eyeGranted
        if (eyeProvider == null && eyeGranted && trackingStarted) {
            eyePermRetryTimer += dt
            if (eyePermRetryTimer > 1.2f) {
                eyePermRetryTimer = 0f
                try {
                    val ep = EyeTrackingProvider()
                    val er = ep.start()
                    eyeProvider = ep
                    Log.i(TAG, "EyeTrackingProvider started: $er")
                } catch (t: Throwable) {
                    Log.w(TAG, "EyeTrackingProvider start failed", t)
                }
            }
        }

        crushCooldown = max(0f, crushCooldown - dt)
        pokeSoundCooldown = max(0f, pokeSoundCooldown - dt)
        squishSoundTimer = max(0f, squishSoundTimer - dt)
        pointerIdleSec += dt

        // 首次拿到 HMD 位置时把玩具摆到正前方
        if (!placedOnce || recenterPending) {
            placeInFrontOfUser()
        }
        ensureHandVisuals()
        val hpTick = handProvider
        val hdTick = try { hpTick?.latestData } catch (_: Throwable) { null }

        // 每帧更新摆放位置：默认智能跟手（托在掌心上方），无手或悬浮模式时保持正前方固定锚点。
        // 用 lerp 平滑插值跟随，手一伸入画面玩具像被吸到掌心一样丝滑过渡，不瞬移。
        val anchor = anchorContainerPos
        val parent = gameRoot.getParent()
        if (parent != null) {
            val modeNow = placementMode
            var followHand = false
            var targetGlobal = anchor
            if (modeNow != PlacementMode.FLOAT) {
                val hiC = when (modeNow) {
                    PlacementMode.LEFT -> if (hdTick?.left != null) 0 else -1
                    PlacementMode.RIGHT -> if (hdTick?.right != null) 1 else -1
                    else -> if (hdTick?.left != null) 0 else if (hdTick?.right != null) 1 else -1
                }
                val poseC = when (hiC) {
                    0 -> hdTick?.left
                    1 -> hdTick?.right
                    else -> null
                }
                if (poseC != null) {
                    try {
                        val palmG = poseC[HandJoint.Index.PALM].position
                        if (palmG.length() > 0.05f) {
                            // 托盘底面托在掌心上方约 2.5cm 处，玩具中心 = 掌心 + (-trayLocalY + 0.025)
                            targetGlobal = Vector3(palmG.x, palmG.y - trayLocalY + 0.025f, palmG.z)
                            followHand = true
                        }
                    } catch (_: Throwable) {}
                }
            }
            val desired = if (followHand && targetGlobal != null) targetGlobal else anchor
            if (desired != null) {
                val targetLocal = parent.convertPositionFrom(desired, null)
                val t = gameRoot.components[TransformComponent::class.java]
                if (t != null) {
                    val cur = t.position
                    val a = if (followHand) 0.28f else 0.10f
                    t.position = Vector3(
                        cur.x + (targetLocal.x - cur.x) * a,
                        cur.y + (targetLocal.y - cur.y) * a,
                        cur.z + (targetLocal.z - cur.z) * a,
                    )
                }
            }
        }
        lockPanelPositions()

        val contacts = ArrayList<SoftBodySim.Contact>()
        val s = currentSpec
        var rubIntensity = 0f
        var rubPan = 0f

        // ---------- 眼动追踪：计算视线与玩具求交，画注视光点并在手捏/戳时做柔和吸附 ----------
        var gazeLocalHit: Vector3? = null
        var eyeDataValid = false
        try {
            val ep = eyeProvider
            if (ep != null && eyePermissionGranted) {
                val ed = ep.latestData
                val epos = ed?.eyePose?.position
                if (epos != null && epos.length() > 0.05f) {
                    eyeDataValid = true
                    val eyeLocal = gameRoot.convertPositionFrom(epos, null)
                    val rotLocal = gameRoot.convertRotationFrom(ed.eyePose.rotation, null)
                    val dirLocal = rotLocal.rotateVector(Vector3(0f, 0f, -1f)).normalize()
                    val rToy = max(s.rx, max(s.ry, s.rz)) * 1.08f
                    val b = eyeLocal.x * dirLocal.x + eyeLocal.y * dirLocal.y + eyeLocal.z * dirLocal.z
                    val cTerm = eyeLocal.length() * eyeLocal.length() - rToy * rToy
                    val disc = b * b - cTerm
                    if (disc > 0f) {
                        val sq = sqrt(disc)
                        var tHit = -b - sq
                        if (tHit < 0f) tHit = -b + sq
                        if (tHit > 0f) {
                            gazeLocalHit = eyeLocal + dirLocal * tHit
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
        eyeTrackingActive = eyeDataValid
        val gazeDot = gazeDotEntity
        if (gazeDot != null) {
            gazeDot.enabled = gazeLocalHit != null
            if (gazeLocalHit != null) gazeDot.components[TransformComponent::class.java]?.position = gazeLocalHit
        }

        // ---------- A. 手部骨骼手势识别（捏 / 揉 / 拉 / 满把攥 / 戳 + 眼动辅助） ----------
        var gestureLabel = if (handTrackingActive) lastGestureText else "🖐 伸出手掌到玩具旁：自动托举，手指捏、掌心揉"
        var handCnt = 0
        val hp = hpTick
        val data = hdTick
        if (hp != null && data != null) {
            try {
                val hands = arrayOf(data.left, data.right)
                val pinches = arrayOf(data.leftPinch, data.rightPinch)
                handTrackingActive = data.left != null || data.right != null
                handCnt = (if (data.left != null) 1 else 0) + (if (data.right != null) 1 else 0)
                val toyRadius = max(s.rx, max(s.ry, s.rz))

                // 眼动吸附函数：只有视线正落在玩具上时才做 26% 的轻量吸附，手仍然是主动作
                fun assist(p: Vector3): Vector3 {
                    val g = gazeLocalHit ?: return p
                    return Vector3(p.x * 0.74f + g.x * 0.26f, p.y * 0.74f + g.y * 0.26f, p.z * 0.74f + g.z * 0.26f)
                }

                for (hi in 0..1) {
                    val pose = hands[hi]
                    val sideName = if (hi == 0) "左" else "右"
                    if (pose == null) {
                        for (k in 0 until 5) fingerMarkers.getOrNull(hi * 5 + k)?.enabled = false
                        prevPalmLocal[hi] = null
                        prevPinchLocal[hi] = null
                        wasPinching[hi] = false
                        continue
                    }

                    val wrist = jointLocal(pose, HandJoint.Index.WRIST)
                    val indexTip = jointLocal(pose, HandJoint.Index.INDEX_TIP)
                    val thumbTip = jointLocal(pose, HandJoint.Index.THUMB_TIP)
                    val palm = jointLocal(pose, HandJoint.Index.PALM)
                    val middleTip = jointLocal(pose, HandJoint.Index.MIDDLE_TIP)
                    val ringTip = jointLocal(pose, HandJoint.Index.RING_TIP)
                    val littleTip = jointLocal(pose, HandJoint.Index.LITTLE_TIP)
                    val indexProx = jointLocal(pose, HandJoint.Index.INDEX_PROXIMAL)
                    val midProx = jointLocal(pose, HandJoint.Index.MIDDLE_PROXIMAL)
                    val ringProx = jointLocal(pose, HandJoint.Index.RING_PROXIMAL)
                    val litProx = jointLocal(pose, HandJoint.Index.LITTLE_PROXIMAL)

                    // 更新指尖自发光触点（托在掌心时能直观看到手指在三维空间里的位置）
                    val tips = arrayOf(thumbTip, indexTip, middleTip, ringTip, littleTip)
                    for (k in 0 until 5) {
                        val mk = fingerMarkers.getOrNull(hi * 5 + k) ?: continue
                        mk.enabled = true
                        val mt = mk.components[TransformComponent::class.java]
                        if (mt != null) {
                            mt.position = tips[k]
                            val sc = if (k < 2 && pinchStrengthLocal(pose, pinches[hi]) > 0.5f) 0.0072f else 0.0045f
                            mt.scaleVector = Vector3(sc, sc, sc)
                        }
                    }

                    val pan = (midPosX(palm) / 0.35f).coerceIn(-1f, 1f)
                    // 捏合强度：结合官方 pinchValue（系统识别捏合）与拇指食指尖距离，双保险
                    val pinchDataVal = pinches[hi]?.let { if (it.isReady) it.pinchValue else 0f } ?: 0f
                    val tx = indexTip.x - thumbTip.x; val ty = indexTip.y - thumbTip.y; val tz = indexTip.z - thumbTip.z
                    val thumbIdxDist = sqrt(tx * tx + ty * ty + tz * tz)
                    val distPinch = ((0.048f - thumbIdxDist) / 0.03f).coerceIn(0f, 1f)
                    val pinchStrength = max(pinchDataVal, distPinch)

                    fun isCurled(tip: Vector3, prox: Vector3): Boolean {
                        val dt2 = (tip - wrist).let { it.length() * it.length() }
                        val dp2 = (prox - wrist).let { it.length() * it.length() }
                        return dt2 < dp2 * 1.15f
                    }
                    val idxCurled = isCurled(indexTip, indexProx)
                    val curledCount = (if (idxCurled) 1 else 0) +
                        (if (isCurled(middleTip, midProx)) 1 else 0) +
                        (if (isCurled(ringTip, ringProx)) 1 else 0) +
                        (if (isCurled(littleTip, litProx)) 1 else 0)

                    val midPos = Vector3((thumbTip.x + indexTip.x) * 0.5f, (thumbTip.y + indexTip.y) * 0.5f, (thumbTip.z + indexTip.z) * 0.5f)
                    val midR = midPos.length()
                    val midSurf = soft.closestSurfacePoint(midPos.x, midPos.y, midPos.z)
                    val midSurfDist = (midSurf - midPos).length()

                    // 手掌相对上一帧在玩具局部坐标下的位移速度（揉面动作的核心特征）
                    val prevPalm = prevPalmLocal[hi]
                    val palmVel = if (prevPalm != null) vscale(palm - prevPalm, 1f / dt) else Vector3.ZERO
                    val palmSpeed = palmVel.length()
                    val palmSurf = soft.closestSurfacePoint(palm.x, palm.y, palm.z)
                    val palmSurfDist = (palmSurf - palm).length()
                    prevPalmLocal[hi] = palm
                    handPeelCooldown[hi] = max(0f, handPeelCooldown[hi] - dt)

                    // 1) 托盘上捏合或伸指碾碎碎片
                    if ((midPos.y < trayLocalY + 0.05f && abs(midPos.x) < 0.30f && abs(midPos.z) < 0.23f && pinchStrength > 0.45f) ||
                        (indexTip.y < trayLocalY + 0.042f && abs(indexTip.x) < 0.30f && abs(indexTip.z) < 0.22f && toolMode == ToolMode.CRUSH)
                    ) {
                        if (crushCooldown <= 0f) {
                            crushCooldown = 0.14f
                            val cx = if (pinchStrength > 0.45f) midPos.x else indexTip.x
                            val cz = if (pinchStrength > 0.45f) midPos.z else indexTip.z
                            wax.crushAt(cx, cz, 0.07f, 1.2f)
                        }
                        gestureLabel = "🖐 在托盘上碾碎碎片（还能积分解压）"
                        wasPinching[hi] = false
                    }
                    // 2) 双指捏合：捏扁 + 捏住一小块往外拉扯/剥壳（识别“捏”的动作）
                    else if (pinchStrength > 0.55f && (midSurfDist < 0.058f || (midR < toyRadius * 1.8f) || toolMode == ToolMode.PINCH || toolMode == ToolMode.PEEL)) {
                        val ap = assist(midPos)
                        if (!wasPinching[hi]) {
                            // 刚捏下去瞬间：先给一记脆壳捏裂冲击 + 低沉噗叽声
                            val hit = wax.applyImpact(ap.x, ap.y, ap.z, toyRadius * 0.7f, 0.85f, tempMode)
                            if (hit > 0) sound.playCrack(pan, 1.0f)
                            sound.playDeepSquish(pan, 0.75f)
                            if (wax.brokenPercent() > 8) gooSim?.ooze(ap, s.coreColor, amount = 2)
                        }
                        val squeeze = (0.058f - thumbIdxDist).coerceIn(0.012f, 0.06f)
                        contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.PINCH, thumbTip.x, thumbTip.y, thumbTip.z, indexTip.x, indexTip.y, indexTip.z, squeeze, toyRadius * 0.85f))

                        val prevPinch = prevPinchLocal[hi]
                        var moveSpeed = 0f
                        if (prevPinch != null && pinchStrength > 0.68f) {
                            val dx = ap.x - prevPinch.x; val dy = ap.y - prevPinch.y; val dz = ap.z - prevPinch.z
                            val dragD = sqrt(dx * dx + dy * dy + dz * dz)
                            moveSpeed = dragD / dt
                            if (dragD > 0.0015f) {
                                // 捏住局部往外扯 -> 软体拉长、蜡壳剥落（橡皮泥拉丝手感）
                                val stretchDepth = (dragD * 16f).coerceIn(0.005f, 0.045f)
                                contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.STRETCH, ap.x, ap.y, ap.z, dx / dragD, dy / dragD, dz / dragD, stretchDepth, toyRadius * 0.7f))
                                if ((dragD > 0.006f || toolMode == ToolMode.PEEL) && handPeelCooldown[hi] <= 0f) {
                                    handPeelCooldown[hi] = 0.14f
                                    val peeled = wax.peelAt(Vector3(ap.x, ap.y, ap.z), 0.03f, Vector3(dx / dragD, dy / dragD + 0.25f, dz / dragD), 1.0f)
                                    if (peeled > 0) {
                                        sound.play(SoundManager.PEEL, pan = pan, volume = 0.8f)
                                        gestureLabel = "撕拉剥壳！捏住扯下 $peeled 片脆壳"
                                    }
                                }
                            }
                            if (moveSpeed > 0.04f) {
                                rubIntensity = max(rubIntensity, (0.25f + moveSpeed * 3.2f).coerceIn(0.2f, 0.85f))
                                rubPan = pan
                            }
                        }
                        prevPinchLocal[hi] = midPos
                        wasPinching[hi] = true
                        if (!gestureLabel.startsWith("撕拉")) {
                            gestureLabel = "👌 ${sideName}手双指捏捏中：捏扁软芯" + if (gazeLocalHit != null) "（眼动辅助瞄准）" else ""
                        }
                    }
                    // 3) 满把抓握攥压（3 根及以上手指弯曲包裹玩具）
                    else if (curledCount >= 3 && palmSurfDist < toyRadius * 1.25f && toolMode != ToolMode.CRUSH) {
                        contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.GRASP, palm.x, palm.y, palm.z, 0f, 0f, 0f, 0.036f, toyRadius * 1.25f))
                        rubIntensity = max(rubIntensity, 0.5f)
                        rubPan = pan
                        gestureLabel = "✊ ${sideName}手满把攥紧大力压爆！"
                        wasPinching[hi] = false
                    }
                    // 4) 掌心揉压（手掌张开贴近玩具来回搓动 -> 切向揉皱软体 + 摩擦声）——识别“揉”的动作
                    else if (palmSurfDist < 0.065f && palmSpeed > 0.07f && curledCount <= 2) {
                        val ap = assist(palmSurf)
                        val vx = palmVel.x / palmSpeed; val vy = palmVel.y / palmSpeed; val vz = palmVel.z / palmSpeed
                        val rubDepth = (palmSpeed * 0.075f).coerceIn(0.008f, 0.042f)
                        // STRETCH 让接触点周围表面顺着手的揉动方向位移（揉面团手感），叠加轻压防止只滑不陷
                        contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.STRETCH, ap.x, ap.y, ap.z, vx, vy, vz, rubDepth, toyRadius * 0.85f))
                        val il = sqrt(ap.x * ap.x + ap.y * ap.y + ap.z * ap.z).coerceAtLeast(1e-4f)
                        contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.POKE, ap.x, ap.y, ap.z, -ap.x / il, -ap.y / il, -ap.z / il, 0.012f, toyRadius * 0.6f))
                        rubIntensity = max(rubIntensity, (palmSpeed * 2.6f).coerceIn(0.22f, 1f))
                        rubPan = pan
                        gestureLabel = "🖐 ${sideName}手掌心揉捏中：面团揉压声随手速变化"
                        wasPinching[hi] = false
                    } else {
                        // 5) 食指伸直戳戳（或指腹慢揉滑动）
                        val idxWristD2 = (indexTip - wrist).length()
                        val proxWristD = (indexProx - wrist).length()
                        val indexExtended = idxWristD2 > proxWristD * 1.35f && !idxCurled
                        val idxSurf = soft.closestSurfacePoint(indexTip.x, indexTip.y, indexTip.z)
                        val nearDist = (idxSurf - indexTip).length()
                        if (indexExtended && (nearDist < 0.032f || (toolMode == ToolMode.POKE && nearDist < 0.06f))) {
                            val ap = assist(indexTip)
                            val ix = -ap.x; val iy = -ap.y; val iz = -ap.z
                            val il = sqrt(ix * ix + iy * iy + iz * iz).coerceAtLeast(1e-4f)
                            val depth = ((0.032f - nearDist.coerceIn(0f, 0.032f)) * 0.6f + 0.014f).coerceIn(0.01f, 0.04f)
                            contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.POKE, ap.x, ap.y, ap.z, ix / il, iy / il, iz / il, depth, toyRadius * 0.5f))
                            gestureLabel = "☝ ${sideName}食指戳戳乐…蜡壳咔咔裂"
                        }
                        wasPinching[hi] = false
                        prevPinchLocal[hi] = null
                    }
                }
                lastHandCount = handCnt
            } catch (t: Throwable) {
                Log.w(TAG, "read hand tracking error", t)
            }
        } else {
            handTrackingActive = false
            lastHandCount = 0
            for (k in 0 until 10) fingerMarkers.getOrNull(k)?.enabled = false
        }

        // ---------- B. 点按 / 拖拽（鼠标、手柄射线、眼睛+捏合）回退接触 ----------
        if (pointerDown) {
            val dx = pointerCurLocal.x - pointerStartLocal.x
            val dy = pointerCurLocal.y - pointerStartLocal.y
            val dz = pointerCurLocal.z - pointerStartLocal.z
            val dragDist = sqrt(dx * dx + dy * dy + dz * dz)
            if (pointerIsTray || toolMode == ToolMode.CRUSH) {
                if (crushCooldown <= 0f) {
                    crushCooldown = 0.14f
                    wax.crushAt(pointerCurLocal.x, pointerCurLocal.z, 0.075f, 1.2f)
                }
                gestureLabel = "在托盘上碾碎碎片！"
            } else if (toolMode == ToolMode.PEEL || (dragDist > 0.045f && wax.brokenPercent() > 10)) {
                // 横向拉拽：剥壳 + 拉丝拉伸
                contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.STRETCH, pointerStartLocal.x, pointerStartLocal.y, pointerStartLocal.z, dx * 8f, dy * 8f, dz * 8f, (0.02f + dragDist * 0.55f).coerceAtMost(0.07f), s.rx * 0.85f))
                if (toolMode == ToolMode.PEEL || dragDist > 0.065f) {
                    val dl = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-4f)
                    val peeled = wax.peelAt(pointerCurLocal, 0.032f, Vector3(dx / dl, dy / dl + 0.3f, dz / dl), 1.2f)
                    if (peeled > 0) {
                        sound.play(SoundManager.PEEL, pan = (pointerCurLocal.x / 0.2f).coerceIn(-1f, 1f), volume = 0.85f)
                        gestureLabel = "撕拉！剥下 $peeled 片脆壳，太解压了！"
                    }
                }
            } else {
                // 普通揉捏：把附近软芯往拖拽方向拉并压向中心
                val depth = (0.018f + dragDist * 0.45f).coerceAtMost(0.05f)
                contacts.add(SoftBodySim.Contact(SoftBodySim.ContactKind.PINCH, pointerStartLocal.x, pointerStartLocal.y, pointerStartLocal.z, pointerCurLocal.x, pointerCurLocal.y, pointerCurLocal.z, depth, s.rx * 0.95f))
                if (squishSoundTimer <= 0f && dragDist > 0.02f) {
                    squishSoundTimer = 0.24f
                    sound.playSquish((pointerCurLocal.x / 0.2f).coerceIn(-1f, 1f), 0.5f)
                    rubIntensity = max(rubIntensity, 0.42f)
                }
            }
            if (pointerIdleSec < 0.8f || gestureLabel.isBlank()) {
                // 保留拖拽时的状态文字
            }
        }
        if (!pointerDown && handCnt == 0 && toolMode != ToolMode.FREE) {
            // 给当前工具模式一个提示
        }

        // ---------- C. 推进软体物理 ----------
        soft.step(dt, contacts, tempMode)

        // 连续湿黏揉捏循环音效：手揉得越快声音越明显、音调微升；一松手 0.2 秒内柔和淡出
        if (rubIntensity > 0.04f && soundOn) {
            sound.updateRubLoop(rubIntensity.coerceIn(0f, 1f), rubPan)
        } else {
            sound.stopRubLoop()
        }
        // 松手慢回弹 Q 弹啵啵声：形变峰值明显回落时触发一次
        reboundSoundCooldown = max(0f, reboundSoundCooldown - dt)
        if (soft.deformAmount > peakDeform) peakDeform = soft.deformAmount
        else if (peakDeform > 0.16f && soft.deformAmount < peakDeform * 0.68f && reboundSoundCooldown <= 0f) {
            sound.playReboundPop((peakDeform * 1.6f).coerceIn(0.25f, 0.65f))
            reboundSoundCooldown = 0.36f
            peakDeform = soft.deformAmount
        }

        // 把软芯位置、法线、顶点色写入软芯网格
        System.arraycopy(soft.pos, 0, cmesh.positions, 0, cmesh.positions.size)
        System.arraycopy(soft.normal, 0, cmesh.normals, 0, cmesh.normals.size)
        System.arraycopy(soft.coreColors(), 0, cmesh.colors, 0, cmesh.colors.size)
        cmesh.uploadVertices()

        // ---------- D. 持续按压损伤蜡壳 ----------
        val newlyDetached = wax.applyContinuousContacts(contacts, dt, tempMode)
        if (newlyDetached > 0) {
            eventBanner = "咔嚓！$newlyDetached 块脆壳崩飞出去了，落地还能二次碾碎！"
        }

        // 软体捏得很扁时直接“捏爆”一圈脆壳 + 喷流心（满足大力捏爆手感）
        if (!reburstTriggered && soft.deformAmount > 0.62f) {
            reburstTriggered = true
            val n = wax.applyImpact(0f, 0f, 0f, s.rx * 1.6f, 1.2f, tempMode, 0f, 0.6f, 0f)
            gooSim?.burst(Vector3(0f, s.ry * 0.2f, 0f), s.filling, s.coreColor, s.coreColor2, count = 40, force = 1.7f)
            sound.playCrack(0f, 1.2f)
            sound.playJuicySplat(0f, 0.95f)
            eventBanner = "💥 满把捏爆！$n 块蜡壳飞射，爆浆狂流～ 快在托盘上碾碎它们！"
        }
        if (soft.deformAmount < 0.3f) reburstTriggered = false

        // 大力捏但没爆时慢慢渗流心汁
        burstCheckTimer += dt
        if (burstCheckTimer > 0.22f) {
            burstCheckTimer = 0f
            if (soft.kneadEnergy > 0.32f && wax.brokenPercent() > 12) {
                val origin = soft.closestSurfacePoint(s.rx * 0.8f, s.ry * 0.2f, 0f)
                gooSim?.ooze(Vector3(origin.x * 1.05f, origin.y, origin.z), s.coreColor, amount = 2)
            }
        }

        // ---------- E. 推进蜡壳碎片 + 托盘物理 + 写入壳网格 ----------
        wax.stepAndWrite(dt, soft, smesh, trayMaterial, trayLocalY)

        // ---------- F. 推进爆浆液滴 ----------
        gooSim?.step(dt, trayLocalY)

        // ---------- G. 小配件跟随整体挤压缩放 ----------
        val squash = soft.deformAmount
        val sy = (1f - squash * 0.48f).coerceAtLeast(0.5f)
        val sxz = 1f / sqrt(sy)
        deformDecorGroup.components[TransformComponent::class.java]?.scaleVector = Vector3(sxz, sy, sxz)

        // ---------- H. 圣诞飘雪动画 ----------
        if (snowOn) {
            for (i in snowEntities.indices) {
                val e = snowEntities[i]
                val t = e.components[TransformComponent::class.java] ?: continue
                val p = t.position
                var ny = p.y - dt * (0.075f + (i % 5) * 0.012f)
                if (ny < -0.55f) ny = 0.85f
                val sx = sin(uiAccum * 0.7f + snowSeeds[i]) * 0.35f
                val sz = cos(uiAccum * 0.55f + snowSeeds[i] * 1.3f) * 0.28f
                t.position = Vector3(sx, ny, sz - 0.08f)
                e.enabled = true
            }
        } else {
            for (e in snowEntities) e.enabled = false
        }

        // ---------- I. 节流刷新 Compose UI 状态（每 0.12 秒一次） ----------
        uiAccum += dt
        if (uiAccum >= 0.12f) {
            uiAccum = 0f
            brokenPercent = wax.brokenPercent()
            looseShards = wax.countLooseShards()
            crushScore = wax.crushScore
            if (handTrackingActive || pointerDown) lastGestureText = gestureLabel
            else if (lastHandCount == 0 && gestureLabel.startsWith("☝").not()) {
                // 保留最近一次事件，不强制覆盖
            }
        }
    }

    /** 读取一个手部关节的全局坐标并转到 gameRoot（玩具局部）坐标系。 */
    private fun jointLocal(pose: HandPose, idx: HandJoint.Index): Vector3 {
        return try {
            val g: Vector3 = pose[idx].position
            // 全局坐标在 Stage FullSpace 下就是 SpatialContainer 坐标（baseEntity = null）
            gameRoot.convertPositionFrom(g, null)
        } catch (_: Throwable) {
            Vector3(0f, -10f, 0f)
        }
    }

    /** 用头显当前位姿把 gameRoot 放到正前方约 50cm、视线略下方（双手最舒服的操作区）。 */
    private fun placeInFrontOfUser() {
        var hmdPos = Vector3(0f, 1.38f, 0f)
        var forward = Vector3(0f, 0f, -1f)
        var usedEye = false
        // 优先用眼动视线落点：眼睛看向哪里，「对准视线」就把玩具放到那里
        try {
            val ep = eyeProvider
            if (ep != null && eyePermissionGranted) {
                val epPose = ep.latestData?.eyePose
                if (epPose != null && epPose.position.length() > 0.05f) {
                    hmdPos = epPose.position
                    val gdir = epPose.rotation.rotateVector(Vector3(0f, 0f, -1f))
                    forward = gdir
                    usedEye = true
                }
            }
        } catch (_: Throwable) {}
        if (!usedEye) try {
            val hmdData = hmdProvider?.latestData
            if (hmdData != null) {
                hmdPos = hmdData.hmdPose.position
                val q = hmdData.hmdPose.rotation
                val dir = q.rotateVector(Vector3(0f, 0f, -1f))
                val fl = Vector3(dir.x, 0f, dir.z)
                if (fl.length() > 0.05f) forward = fl.normalize()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "read hmd pose failed", t)
        }
        // hmdPose 是全局追踪坐标，在 FullSpace Stage 下与 SpatialContainer 坐标一致
        val targetY = (hmdPos.y - 0.25f).coerceIn(0.85f, 1.45f)
        val targetContainer = if (usedEye) {
            Vector3(hmdPos.x + forward.x * 0.42f, hmdPos.y + forward.y * 0.42f, hmdPos.z + forward.z * 0.42f)
        } else {
            Vector3(hmdPos.x + forward.x * 0.50f, targetY, hmdPos.z + forward.z * 0.50f)
        }
        val targetY2 = (targetContainer.y + 0.06f).coerceIn(0.9f, 1.5f)
        val target2 = Vector3(targetContainer.x, targetY2, targetContainer.z)
        val localInViewSpace = try {
            val parent = gameRoot.getParent()
            if (parent != null) parent.convertPositionFrom(target2, null) else target2
        } catch (_: Throwable) {
            target2
        }
        gameRoot.components[TransformComponent::class.java]?.position = localInViewSpace
        anchorContainerPos = target2
        placedOnce = true
        recenterPending = false
        val actualContainer = gameRoot.convertPositionTo(Vector3.ZERO, null)
        Log.i(TAG, "Toy placed target=$target2 actualContainer=$actualContainer localInParent=$localInViewSpace hmd=$hmdPos parent=${gameRoot.getParent()}")
    }

    /** 界面销毁时释放全部资源。 */
    fun stopAndDestroy() {
        if (disposed) return
        disposed = true
        try { scope?.cancel() } catch (_: Throwable) {}
        try { handProvider?.stop() } catch (_: Throwable) {}
        try { eyeProvider?.stop() } catch (_: Throwable) {}
        try { hmdProvider?.stop() } catch (_: Throwable) {}
        try { gooSim?.release() } catch (_: Throwable) {}
        try { coreMeshRes?.release() } catch (_: Throwable) {}
        try { shellMeshRes?.release() } catch (_: Throwable) {}
        try { unitSphereMesh.close() } catch (_: Throwable) {}
        try { unitBoxMesh.close() } catch (_: Throwable) {}
        try { unitConeMesh.close() } catch (_: Throwable) {}
        try { unitCylMesh.close() } catch (_: Throwable) {}
        try { sound.release() } catch (_: Throwable) {}
        try { gameRoot.destroy(true) } catch (_: Throwable) {}
        Log.i(TAG, "SquishyEngine destroyed cleanly")
    }
}
