package com.example.squishywonderland.p7f3a9c2e.content

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import com.example.squishywonderland.p7f3a9c2e.game.SquishyEngine
import com.example.squishywonderland.p7f3a9c2e.game.model.TempMode
import com.example.squishywonderland.p7f3a9c2e.game.model.ToolMode
import com.example.squishywonderland.p7f3a9c2e.game.model.PlacementMode
import com.example.squishywonderland.p7f3a9c2e.game.model.ToppingKind
import com.example.squishywonderland.p7f3a9c2e.game.model.ToyCatalog
import com.example.squishywonderland.p7f3a9c2e.game.model.ToyCategory
import com.example.squishywonderland.p7f3a9c2e.game.model.TrayMaterial
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.LinearProgressIndicator
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.ToggleableChip
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.SpatialViewAttachments
import com.pico.spatial.ui.foundation.gesture.TargetEntity
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.foundation.layout.offset
import com.pico.spatial.ui.foundation.layout.requiredDepth
import com.pico.spatial.ui.foundation.material.backgroundMaterial
import com.pico.spatial.ui.platform.Material

/**
 * 圣诞捏捏奇境主界面。
 *
 * 坐标经验（在 PICO 模拟器 Stage Mixed 下实测）：
 * - 舞台原点 absPos 位于地面 y≈0，而不是眼睛高度（HMD 眼睛高度 y≈1.65m，玩具放在容器空间 (0, 1.46, -0.5)）。
 * - 如果直接把 2D 面板放进普通 Box，它们会落在地面附近，不在视野里。
 * - AttachmentPanel 在 Mixed 混排 Stage 下子窗口不创建 Surface（isVisible=false），因此这里把 4 块 2D 面板
 *   直接放进与 SpatialView 相同的主窗口图层树，并用 graphicsLayer 的 translationX/Y（像素，向上为负）
 *   配合 Modifier.offset(z = ...Dp) 把每块面板推到眼前半空的指定三维位置，再用 rotate3D 让侧板微微朝向玩家。
 */
@Composable
fun HomeStage() {
    val context = LocalContext.current
    val activity = remember(context) { findActivity(context) }
    val engine = remember { SquishyEngine(context) }

    fun requestHandPermission() {
        val toAsk = arrayListOf<String>()
        if (context.checkSelfPermission(SquishyEngine.HAND_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            toAsk.add(SquishyEngine.HAND_PERMISSION)
        }
        if (context.checkSelfPermission(SquishyEngine.EYE_PERMISSION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            toAsk.add(SquishyEngine.EYE_PERMISSION)
        }
        if (toAsk.isNotEmpty() && activity != null) {
            ActivityCompat.requestPermissions(activity, toAsk.toTypedArray(), 1001)
        }
    }

    LaunchedEffect(Unit) { requestHandPermission() }

    DisposableEffect(Unit) {
        onDispose { engine.stopAndDestroy() }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        SpatialView(
            modifier = Modifier
                .fillMaxSize()
                .requiredDepth(1400.dp)
                .pointerInput(Unit) {
                    detectSpatialTapGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                    ) { tap ->
                        val p = tap.position
                        val local = engine.viewPixelToToyLocal(p.x.toFloat(), p.y.toFloat(), p.z.toFloat())
                        engine.onSpatialTap(local, tap.targetEntity)
                    }
                }
                .pointerInput(Unit) {
                    detectSpatialDragGesture(
                        context = context,
                        targetedToEntity = TargetEntity.any(),
                        onDragStart = { loc: com.pico.spatial.ui.geometry.Offset3D, dv ->
                            val local = engine.viewPixelToToyLocal(loc.x.toFloat(), loc.y.toFloat(), loc.z.toFloat())
                            engine.onSpatialDragStart(local, dv.targetEntity)
                        },
                        onDragEnd = { engine.onSpatialDragEnd() },
                        onDragCancel = { engine.onSpatialDragEnd() },
                    ) { dv ->
                        engine.onSpatialDrag(Vector3(dv.dragAmount.x.toFloat(), dv.dragAmount.y.toFloat(), dv.dragAmount.z.toFloat()), dv.targetEntity)
                    }
                },
            initial = { content: SpatialViewContent, _: SpatialViewAttachments ->
                engine.attach(content)
            },
            update = { _, _ -> },
        )

        // 顶部标题与快捷操作条
        Box(
            modifier = Modifier
                .graphicsLayer { translationX = -83f; translationY = -4620f; scaleX = 0.6f; scaleY = 0.6f }
                .offset(z = (-340).dp),
        ) {
            PicoTheme { TopPanelContent(engine) }
        }

        // 左侧面板：玩具切换 / DIY 工坊
        if (!engine.diyOpen) {
            Box(
                modifier = Modifier
                    .graphicsLayer { translationX = -505f; translationY = -4260f; scaleX = 0.6f; scaleY = 0.6f }
                    .offset(z = (-340).dp),
            ) {
                PicoTheme { LeftPanelContent(engine) }
            }
        } else {
            Box(
                modifier = Modifier
                    .graphicsLayer { translationX = -505f; translationY = -4150f; scaleX = 0.6f; scaleY = 0.6f }
                    .offset(z = (-340).dp),
            ) {
                PicoTheme { DiyPanelContent(engine) }
            }
        }

        // 右侧手感面板
        Box(
            modifier = Modifier
                .graphicsLayer { translationX = 335f; translationY = -4260f; scaleX = 0.6f; scaleY = 0.6f }
                .offset(z = (-340).dp),
        ) {
            PicoTheme { RightPanelContent(engine) }
        }
    }
}

@Composable
private fun TopPanelContent(engine: SquishyEngine) {
    Column(
        modifier = Modifier
            .width(420.dp)
            .backgroundMaterial(enable = true, style = Material.Regular)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "🎄 ${engine.activeSpec.name}",
                color = PicoTheme.colorScheme.labelPrimary,
                style = PicoTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = { engine.requestRecenter() }) { Text("对准视线") }
            Button(onClick = { engine.resetToy() }) { Text("新玩具") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("破坏 ${engine.brokenPercent}%", color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
            LinearProgressIndicator(progress = { engine.brokenPercent / 100f }, modifier = Modifier.width(80.dp))
            Text("积分 ${engine.crushScore}", color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Button(onClick = { engine.burstDemo() }) { Text("💥 捏爆") }
            ToggleableChip(label = { Text("🧪 淋蜡工坊") }, isToggleOn = engine.diyOpen, onClick = { engine.diyOpen = !engine.diyOpen })
        }
        Text(text = engine.eventBanner, color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.bodySmall)
    }
}

@Composable
private fun LeftPanelContent(engine: SquishyEngine) {
    var selectedCategory by remember { mutableStateOf(ToyCategory.XMAS.name) }

    Column(
        modifier = Modifier
            .width(225.dp)
            .backgroundMaterial(enable = true, style = Material.Regular)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("🎄 33 款捏捏乐", color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.labelMedium)

        for (row in ToyCategory.entries.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (cat in row) {
                    ToggleableChip(
                        label = { Text(cat.label.take(2), softWrap = false, maxLines = 1) },
                        isToggleOn = selectedCategory == cat.name,
                        onClick = { selectedCategory = cat.name },
                    )
                }
            }
        }

        val toys = ToyCatalog.ALL.filter { it.category.name == selectedCategory }
        for (row in toys.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (toy in row) {
                    val isSelected = toy.id == engine.currentToyId && engine.activeSpec.id != -1
                    ToggleableChip(
                        label = { Text(toy.name.replace("圣诞", "").take(3), softWrap = false, maxLines = 1) },
                        isToggleOn = isSelected,
                        onClick = { engine.selectToy(toy.id) },
                    )
                }
            }
        }

        Text("交互模式", color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.labelMedium)
        val shortModes = listOf("自由", "戳戳", "捏拉", "满把", "剥壳", "碾碎")
        for ((idx, row) in ToolMode.entries.chunked(3).withIndex()) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for ((j, mode) in row.withIndex()) {
                    ToggleableChip(label = { Text(shortModes[idx * 3 + j], softWrap = false, maxLines = 1) }, isToggleOn = engine.toolMode == mode, onClick = { engine.changeToolMode(mode) })
                }
            }
        }
        Text(text = engine.toolMode.hint, color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
    }
}

@Composable
private fun RightPanelContent(engine: SquishyEngine) {
    Column(
        modifier = Modifier
            .width(235.dp)
            .backgroundMaterial(enable = true, style = Material.Regular)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("手托方式（玩具放手心）", color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.labelMedium)
        for (row in PlacementMode.entries.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (pm in row) {
                    ToggleableChip(label = { Text(when(pm) { PlacementMode.AUTO -> "跟手"; PlacementMode.LEFT -> "左托"; PlacementMode.RIGHT -> "右托"; PlacementMode.FLOAT -> "悬浮" }, softWrap = false, maxLines = 1) }, isToggleOn = engine.placementMode == pm, onClick = { engine.changePlacementMode(pm) })
                }
            }
        }

        Text("冰箱手感温度", color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (tm in TempMode.entries) {
                ToggleableChip(label = { Text(tm.label.take(2), softWrap = false, maxLines = 1) }, isToggleOn = engine.tempMode == tm, onClick = { engine.setTemp(tm) })
            }
        }

        Text("托盘材质（弹跳与声音）", color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (tm in TrayMaterial.entries) {
                ToggleableChip(label = { Text(tm.label.take(2), softWrap = false, maxLines = 1) }, isToggleOn = engine.trayMaterial == tm, onClick = { engine.changeTrayMaterial(tm) })
            }
        }

        Text("氛围与立体声", color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.labelMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToggleableChip(label = { Text("音效") }, isToggleOn = engine.soundOn, onClick = { engine.toggleSound(!engine.soundOn) })
            ToggleableChip(label = { Text("铃儿响叮当BGM") }, isToggleOn = engine.bgmOn, onClick = { engine.toggleBgm(!engine.bgmOn) })
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ToggleableChip(label = { Text("圣诞飘雪") }, isToggleOn = engine.snowOn, onClick = { engine.toggleSnow(!engine.snowOn) })
            ToggleableChip(label = { Text("圣诞摆件") }, isToggleOn = engine.decorOn, onClick = { engine.toggleDecor(!engine.decorOn) })
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { engine.embedShardsBack() }) { Text("嵌回软芯") }
            Button(onClick = { engine.crushTrayAll() }) { Text("碾整盘") }
        }
        Text(
            text = (if (engine.handTrackingActive) "🖐 手势已连" else "🖐 等待手部入镜") + (if (engine.eyeTrackingActive) " · 👁 眼动已连" else " · 👁 未连接") + " · " + engine.lastGestureText,
            color = PicoTheme.colorScheme.labelSecondary,
            style = PicoTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun DiyPanelContent(engine: SquishyEngine) {
    val coreScroll = rememberScrollState()
    val waxScroll = rememberScrollState()
    val toppingScroll = rememberScrollState()
    Column(
        modifier = Modifier
            .width(235.dp)
            .backgroundMaterial(enable = true, style = Material.Regular)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("🧪 DIY 淋蜡工坊", color = PicoTheme.colorScheme.labelPrimary, style = PicoTheme.typography.titleMedium)

        Text("1. 软芯内馅配方", color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
        Row(modifier = Modifier.horizontalScroll(coreScroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToyCatalog.CORE_RECIPES.forEachIndexed { idx, r ->
                ToggleableChip(label = { Text(r.name.take(4)) }, isToggleOn = engine.diyCoreIdx == idx, onClick = { engine.diyCoreIdx = idx })
            }
        }

        Text("2. 蜡壳颜色", color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
        Row(modifier = Modifier.horizontalScroll(waxScroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ToyCatalog.WAX_COLORS.forEachIndexed { idx, pair ->
                ToggleableChip(label = { Text(pair.first.take(4)) }, isToggleOn = engine.diyWaxIdx == idx, onClick = { engine.diyWaxIdx = idx })
            }
        }

        Text("3. 蜡壳层数", color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (l in 1..3) {
                ToggleableChip(label = { Text("${l}层蜡", softWrap = false, maxLines = 1) }, isToggleOn = engine.diyLayers == l, onClick = { engine.diyLayers = l })
            }
        }

        Text("4. 表面撒料", color = PicoTheme.colorScheme.labelSecondary, style = PicoTheme.typography.bodySmall)
        Row(modifier = Modifier.horizontalScroll(toppingScroll), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (tk in listOf(ToppingKind.NONE, ToppingKind.GOLD, ToppingKind.SESAME, ToppingKind.SUGAR, ToppingKind.COCO)) {
                ToggleableChip(label = { Text(tk.label.take(4)) }, isToggleOn = engine.diyToppingName == tk.name, onClick = { engine.diyToppingName = tk.name })
            }
        }

        Button(onClick = { engine.pourWaxAndFreeze() }, modifier = Modifier.fillMaxWidth()) {
            Text("🔥 淋上热蜡 · 速冻开捏")
        }
    }
}

private tailrec fun findActivity(context: Context): Activity? {
    return when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }
}


