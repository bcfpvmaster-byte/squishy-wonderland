package com.example.squishywonderland.p7f3a9c2e.game.model

/**
 * 捏捏乐目录配置（33 款 = 29 款经典 + 4 款圣诞限定）。
 *
 * 新手改参数指南：
 * 1. 想加新捏捏乐：在 [ToyCatalog.ALL] 列表里照着现有条目复制一行改名字、颜色和尺寸即可。
 * 2. 颜色统一写十六进制 sRGB 字符串（例如 "#FFD24A"），程序会自动转成 PBR 线性颜色。
 * 3. 尺寸单位全部是【米】，0.07 大约是一个 7cm 半径（14cm 直径）的手掌大小捏捏乐。
 * 4. brittleness 越大蜡壳越脆（轻轻一捏就裂）；rebound 越大松手回弹越快；
 *    plasticity 越大越“留印子”（年糕/史莱姆手感），松手后慢慢恢复。
 */
data class Rgb(val r: Float, val g: Float, val b: Float) {
    companion object {
        /** 把 "#RRGGBB" 转成线性 RGB（PBR 材质与顶点色都用线性空间，颜色才不会发白失真）。 */
        fun fromHex(hex: String): Rgb {
            val s = hex.removePrefix("#")
            val sr = s.substring(0, 2).toInt(16) / 255f
            val sg = s.substring(2, 4).toInt(16) / 255f
            val sb = s.substring(4, 6).toInt(16) / 255f
            fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
            return Rgb(lin(sr), lin(sg), lin(sb))
        }
    }
}

/** 捏捏乐外形骨架类型。 */
enum class ShapeKind {
    /** 圆润球体/微椭球（橘子、苹果、圆球软泥）。 */
    SPHERE,
    /** 上尖下圆的蛋形（咸鸭蛋、牛油果）。 */
    EGG,
    /** 带微弯果尖的芒果形。 */
    MANGO,
    /** 汉堡顶层面包穹顶（下方另配肉饼/芝士层）。 */
    BURGER,
    /** 小猫爪（手掌形软垫 + 四个脚趾肉球实体）。 */
    PAW,
    /** 圆角方砖（吐司、抹茶生巧、芋泥块）。 */
    TOAST,
    /** 圆润锥体（胡萝卜等）。 */
    CONE,
    /** 扁圆饼（巧克力派、马卡龙、舒芙蕾、煎蛋、雪花奶皮）。 */
    DISC,
    /** 姜饼人扁平轮廓。 */
    GINGER,
    /** 圆润热红酒杯（配杯柄）。 */
    MUG,
    /** 上下微凹的苹果形（圣诞平安果）。 */
    APPLE,
}

/** 内馅/爆浆流体类型。 */
enum class FillKind(val label: String) {
    GEL("Q弹凝胶"),
    BURST("爆浆流心"),
    YOLK_OIL("蛋黄油"),
    BUBBLE("气泡水"),
    PEARL("波波珍珠"),
    MARBLE("大理石混色"),
    SYRUP("浓稠拉丝"),
}

/** 蜡壳表面装饰碎屑（用顶点色绘制，零额外 DrawCall）。 */
enum class ToppingKind(val label: String) {
    NONE("无装饰"),
    SESAME("白芝麻"),
    SALT("盐粒闪粉"),
    COCO("椰蓉雪花"),
    SUGAR("彩色糖针"),
    GOLD("圣诞金箔"),
    SPECKLE("斑点颗粒"),
}

/** 玩具分类页签。 */
enum class ToyCategory(val label: String, val emoji: String) {
    CRISPY("脆皮蜡壳", "🥚"),
    CUTE("软萌造型", "🍔"),
    BUBBLE("气泡捏捏", "🫧"),
    SLIME("史莱姆泥", "🍡"),
    XMAS("圣诞限定", "🎄"),
}

/** 捏捏乐规格数据类。 */
data class ToySpec(
    val id: Int,
    val name: String,
    val desc: String,
    val category: ToyCategory,
    val shape: ShapeKind,
    val rx: Float, // X 方向半径（米）
    val ry: Float, // Y 方向半径（米）
    val rz: Float, // Z 方向半径（米）
    val shellHex: String,
    val shellHex2: String, // 副色：用于腮红渐变、大理石纹、糖霜纹
    val coreHex: String,   // 内馅主色
    val coreHex2: String,  // 内馅副色（爆浆颗粒感/大理石纹）
    val shellRoughness: Float = 0.34f, // 蜡壳粗糙度（越低越像亮面蜡/漆面）
    val coreRoughness: Float = 0.14f,  // 内馅粗糙度（低=湿润水光感）
    val shellOpacity: Float = 1f,      // 蜡壳不透明度（<1 有果冻蜡透光感）
    val waxLayers: Int = 2,            // 蜡壳层数（1 薄脆、2 标准、3 厚脆）
    val brittleness: Float = 1f,       // 脆度倍率
    val rebound: Float = 1f,           // 回弹速度倍率
    val plasticity: Float = 0.08f,     // 可塑性/留印程度
    val stretch: Float = 1f,           // 拉丝拉伸倍率
    val filling: FillKind = FillKind.GEL,
    val topping: ToppingKind = ToppingKind.NONE,
) {
    val shellColor: Rgb get() = Rgb.fromHex(shellHex)
    val shellColor2: Rgb get() = Rgb.fromHex(shellHex2)
    val coreColor: Rgb get() = Rgb.fromHex(coreHex)
    val coreColor2: Rgb get() = Rgb.fromHex(coreHex2)
}

/** 托盘材质（影响碎片弹跳高度、声音与外观）。 */
enum class TrayMaterial(val label: String, val restitution: Float, val bounceSound: String) {
    CERAMIC("白瓷托盘", 0.56f, "ceramic"),
    WOOD("胡桃木盘", 0.34f, "wood"),
    SILICONE("硅胶软垫", 0.15f, "silicone"),
}

/** 冰箱/手温温度档位（改变脆度与回弹）。 */
enum class TempMode(val label: String, val tempC: Int, val brittleMul: Float, val reboundMul: Float) {
    FROZEN("冰脆 -4°C", -4, 1.55f, 0.82f),
    ROOM("室温 22°C", 22, 1.0f, 1.0f),
    WARM("手温 36°C", 36, 0.62f, 1.35f),
}

/** 交互工具模式。 */
enum class ToolMode(val label: String, val hint: String) {
    FREE("自由手势", "指伸戳壳 · 双指捏拉 · 满把握压 · 横向拉剥壳"),
    POKE("戳戳乐", "单指/点击重点戳穿蜡壳"),
    PINCH("捏捏拉伸", "捏住两侧挤压拉伸，揉出大理石纹"),
    GRASP("满把捏爆", "整手攥紧大力压爆，碎片四溅"),
    PEEL("剥壳模式", "捏住脆皮向两侧撕开大片壳"),
    CRUSH("托盘碾碎", "在托盘上划动/点击，把碎片二次碾成渣"),
}

object ToyCatalog {
    // 颜色小工具常量
    private const val CREAM = "#FFF6E5"
    private const val MILK = "#FFFDF7"

    val ALL: List<ToySpec> = listOf(
        // ==================== 一、脆皮蜡壳（8 款经典） ====================
        ToySpec(
            1, "咸鸭蛋", "乳白薄蜡壳 · 一捏红油蛋黄爆浆", ToyCategory.CRISPY, ShapeKind.EGG,
            0.064f, 0.078f, 0.064f, "#F5EFE0", "#E3D7BE", "#FF7A14", "#FFB52E",
            shellRoughness = 0.42f, coreRoughness = 0.1f, waxLayers = 2, brittleness = 1.25f,
            rebound = 1.2f, filling = FillKind.YOLK_OIL, topping = ToppingKind.SPECKLE,
        ),
        ToySpec(
            2, "爆浆芒果", "金黄红晕蜡皮 · 大块芒果浆飞溅", ToyCategory.CRISPY, ShapeKind.MANGO,
            0.068f, 0.082f, 0.062f, "#FFC92E", "#FF6E5E", "#FFB814", "#FF8F00",
            shellRoughness = 0.28f, waxLayers = 2, brittleness = 1.3f, rebound = 1.05f,
            filling = FillKind.BURST, topping = ToppingKind.SPECKLE,
        ),
        ToySpec(
            3, "草莓脆壳", "淡粉糖霜壳 · 草莓果酱流心", ToyCategory.CRISPY, ShapeKind.SPHERE,
            0.07f, 0.068f, 0.07f, "#FFB3C6", "#FFF0F4", "#E62E52", "#FF7A96",
            shellRoughness = 0.38f, waxLayers = 2, brittleness = 1.2f, filling = FillKind.BURST,
            topping = ToppingKind.SESAME,
        ),
        ToySpec(
            4, "抹茶生巧", "微苦抹茶脆皮 · 浓黑生巧流心", ToyCategory.CRISPY, ShapeKind.TOAST,
            0.072f, 0.048f, 0.064f, "#8DB255", "#B5D187", "#4A2416", "#6E3A22",
            shellRoughness = 0.32f, coreRoughness = 0.1f, waxLayers = 2, brittleness = 1.35f,
            rebound = 1.1f, filling = FillKind.BURST,
        ),
        ToySpec(
            5, "蓝莓奶冻", "雪白蜡衣 · 蓝莓紫爆浆奶冻", ToyCategory.CRISPY, ShapeKind.SPHERE,
            0.07f, 0.07f, 0.07f, "#FBF7FF", "#E3D7FF", "#5A2BB8", "#8A5CF6",
            shellRoughness = 0.24f, coreRoughness = 0.12f, waxLayers = 1, brittleness = 1.4f,
            filling = FillKind.GEL, topping = ToppingKind.SPECKLE,
        ),
        ToySpec(
            6, "葡萄冰皮", "半透明冰紫蜡皮 · 葡萄汽水", ToyCategory.CRISPY, ShapeKind.SPHERE,
            0.066f, 0.066f, 0.066f, "#B58CFF", "#E1C8FF", "#8E35D6", "#C36BFF",
            shellRoughness = 0.18f, shellOpacity = 0.86f, waxLayers = 1, brittleness = 1.45f,
            filling = FillKind.BUBBLE,
        ),
        ToySpec(
            7, "巧克力派", "脆巧克力涂层 · 云朵棉花糖夹心", ToyCategory.CRISPY, ShapeKind.DISC,
            0.08f, 0.042f, 0.08f, "#5A2D18", "#7D452B", "#FFF3DC", "#FFE2B8",
            shellRoughness = 0.3f, waxLayers = 2, brittleness = 1.3f, rebound = 1.4f,
            filling = FillKind.GEL, topping = ToppingKind.SPECKLE,
        ),
        ToySpec(
            8, "青柠气泡蜡", "青柠绿亮面蜡 · 气泡汽水噗噗", ToyCategory.CRISPY, ShapeKind.SPHERE,
            0.068f, 0.068f, 0.068f, "#B7E64B", "#E2FF8A", "#D8FF4F", "#8FD61F",
            shellRoughness = 0.2f, shellOpacity = 0.88f, waxLayers = 1, brittleness = 1.35f,
            filling = FillKind.BUBBLE,
        ),

        // ==================== 二、软萌造型（9 款经典） ====================
        ToySpec(
            9, "芝士汉堡", "芝麻面包蜡壳 · 肉饼芝士层层压扁", ToyCategory.CUTE, ShapeKind.BURGER,
            0.088f, 0.056f, 0.088f, "#D98A38", "#F5B95F", "#6B311B", "#FFC93C",
            shellRoughness = 0.36f, waxLayers = 1, brittleness = 1.1f, rebound = 0.9f,
            filling = FillKind.GEL, topping = ToppingKind.SESAME,
        ),
        ToySpec(
            10, "双层巨无霸", "深烤色厚壳 · 双层肉饼超满足", ToyCategory.CUTE, ShapeKind.BURGER,
            0.092f, 0.068f, 0.092f, "#B86225", "#E3954B", "#4E2214", "#F7B82D",
            shellRoughness = 0.4f, waxLayers = 2, brittleness = 1.05f, rebound = 0.85f,
            filling = FillKind.GEL, topping = ToppingKind.SESAME,
        ),
        ToySpec(
            11, "小猫爪", "奶白粉肉垫 · 捏捏软萌猫掌", ToyCategory.CUTE, ShapeKind.PAW,
            0.074f, 0.052f, 0.074f, "#FFE3EC", "#FFB7CE", "#FF7FA8", "#FFC4D8",
            shellRoughness = 0.45f, waxLayers = 1, brittleness = 0.9f, rebound = 1.0f,
            plasticity = 0.15f, filling = FillKind.GEL,
        ),
        ToySpec(
            12, "吐司方砖", "奶黄烤边吐司 · 奶油白软芯回弹", ToyCategory.CUTE, ShapeKind.TOAST,
            0.082f, 0.062f, 0.072f, "#E5A954", "#F8D99B", "#FFF3D1", "#FFE5AC",
            shellRoughness = 0.52f, waxLayers = 2, brittleness = 1.05f, rebound = 0.8f,
            filling = FillKind.GEL,
        ),
        ToySpec(
            13, "胡萝卜", "脆橙蜡皮胡萝卜 · 奶油胡萝卜泥", ToyCategory.CUTE, ShapeKind.CONE,
            0.05f, 0.095f, 0.05f, "#FF7B24", "#FFB35C", "#FF9B2F", "#FFD06B",
            shellRoughness = 0.33f, waxLayers = 2, brittleness = 1.3f, filling = FillKind.GEL,
            topping = ToppingKind.SPECKLE,
        ),
        ToySpec(
            14, "甜玉米", "金黄颗粒玉米 · 甜玉米浓浆", ToyCategory.CUTE, ShapeKind.SPHERE,
            0.056f, 0.092f, 0.056f, "#FFD93B", "#FFF08A", "#FFBE1A", "#FFE259",
            shellRoughness = 0.38f, waxLayers = 2, brittleness = 1.25f, filling = FillKind.BURST,
            topping = ToppingKind.SPECKLE,
        ),
        ToySpec(
            15, "水蜜桃", "粉嫩渐变蜜桃 · 蜜桃乌龙爆汁", ToyCategory.CUTE, ShapeKind.MANGO,
            0.072f, 0.074f, 0.072f, "#FFC2D1", "#FF7B9C", "#FF5E8E", "#FFA3BF",
            shellRoughness = 0.42f, waxLayers = 2, brittleness = 1.2f, filling = FillKind.BURST,
        ),
        ToySpec(
            16, "牛油果", "翠绿果皮 · 绵密牛油果泥配果核", ToyCategory.CUTE, ShapeKind.EGG,
            0.068f, 0.084f, 0.068f, "#4D7C28", "#7FAE46", "#B6D95C", "#D5ED8C",
            shellRoughness = 0.48f, coreRoughness = 0.25f, waxLayers = 2, brittleness = 1.15f,
            filling = FillKind.GEL, topping = ToppingKind.SPECKLE,
        ),
        ToySpec(
            17, "溏心煎蛋", "蛋白蜡皮 · 爆浆溏心蛋黄", ToyCategory.CUTE, ShapeKind.DISC,
            0.088f, 0.036f, 0.084f, "#FFFDF4", "#F2EAD8", "#FF9E0D", "#FFC93C",
            shellRoughness = 0.3f, coreRoughness = 0.08f, waxLayers = 2, brittleness = 1.3f,
            filling = FillKind.YOLK_OIL,
        ),

        // ==================== 三、气泡捏捏（6 款经典） ====================
        ToySpec(
            18, "气泡马卡龙", "雾霾蓝饼干壳 · 香草奶油夹心", ToyCategory.BUBBLE, ShapeKind.DISC,
            0.08f, 0.045f, 0.08f, "#8FD3F4", "#C6ECFF", "#FFF4D6", "#FFE6A8",
            shellRoughness = 0.45f, waxLayers = 2, brittleness = 1.4f, filling = FillKind.BUBBLE,
            topping = ToppingKind.SUGAR,
        ),
        ToySpec(
            19, "星空泡泡球", "深紫银河蜡球 · 星云混色凝胶", ToyCategory.BUBBLE, ShapeKind.SPHERE,
            0.07f, 0.07f, 0.07f, "#3E2B8F", "#8E4EC6", "#2B1B69", "#FF6EC7",
            shellRoughness = 0.2f, shellOpacity = 0.92f, waxLayers = 1, brittleness = 1.25f,
            rebound = 0.85f, filling = FillKind.MARBLE, topping = ToppingKind.GOLD,
        ),
        ToySpec(
            20, "珍珠奶茶", "奶茶色脆壳 · 黑糖波波爆浆", ToyCategory.BUBBLE, ShapeKind.SPHERE,
            0.07f, 0.072f, 0.07f, "#D9AE7C", "#F2D2AA", "#8C5532", "#2B170E",
            shellRoughness = 0.3f, waxLayers = 2, brittleness = 1.2f, filling = FillKind.PEARL,
        ),
        ToySpec(
            21, "可乐爆珠", "冰透可乐棕 · 气泡碳酸噗噗声", ToyCategory.BUBBLE, ShapeKind.SPHERE,
            0.064f, 0.076f, 0.064f, "#6B3418", "#A85E2C", "#5E260C", "#C8752B",
            shellRoughness = 0.16f, shellOpacity = 0.82f, waxLayers = 1, brittleness = 1.4f,
            filling = FillKind.BUBBLE,
        ),
        ToySpec(
            22, "云朵舒芙蕾", "松软厚烧蛋糕 · 香草卡仕达流心", ToyCategory.BUBBLE, ShapeKind.DISC,
            0.084f, 0.05f, 0.084f, "#FFE7B8", "#FFF6DF", "#FFD36B", "#FFF0BC",
            shellRoughness = 0.55f, waxLayers = 1, brittleness = 1.05f, rebound = 1.3f,
            filling = FillKind.BURST, topping = ToppingKind.COCO,
        ),
        ToySpec(
            23, "彩虹软糖球", "七彩糖果脆壳 · 彩虹糖浆旋涡", ToyCategory.BUBBLE, ShapeKind.SPHERE,
            0.07f, 0.07f, 0.07f, "#FF6B8B", "#6BCBFF", "#FF4F87", "#FFD23F",
            shellRoughness = 0.18f, coreRoughness = 0.12f, waxLayers = 2, brittleness = 1.2f,
            filling = FillKind.MARBLE, topping = ToppingKind.SUGAR,
        ),

        // ==================== 四、史莱姆软泥（6 款经典） ====================
        ToySpec(
            24, "大理石牛乳泥", "粉白大理石纹 · 揉捏混色超解压", ToyCategory.SLIME, ShapeKind.TOAST,
            0.078f, 0.064f, 0.072f, "#FFD9E8", "#FFFFFF", "#FF8FB8", "#FFFDF8",
            shellRoughness = 0.3f, waxLayers = 1, brittleness = 0.85f, rebound = 0.45f,
            plasticity = 0.42f, stretch = 1.7f, filling = FillKind.MARBLE,
        ),
        ToySpec(
            25, "薄荷冰沙", "冰蓝薄荷脆壳 · 碎冰沙拉丝泥", ToyCategory.SLIME, ShapeKind.SPHERE,
            0.072f, 0.068f, 0.072f, "#7EE8D8", "#C8FFF4", "#3ED6B8", "#E8FFFA",
            shellRoughness = 0.28f, waxLayers = 1, brittleness = 1.15f, rebound = 0.5f,
            plasticity = 0.38f, stretch = 1.6f, filling = FillKind.MARBLE, topping = ToppingKind.COCO,
        ),
        ToySpec(
            26, "熔岩巧克力", "黑巧厚蜡壳 · 温热熔岩酱拉丝", ToyCategory.SLIME, ShapeKind.SPHERE,
            0.072f, 0.07f, 0.072f, "#3E1D10", "#6A341C", "#5A2310", "#8F3F1D",
            shellRoughness = 0.24f, coreRoughness = 0.08f, waxLayers = 3, brittleness = 1.1f,
            rebound = 0.4f, plasticity = 0.3f, stretch = 1.8f, filling = FillKind.SYRUP,
        ),
        ToySpec(
            27, "芋泥波波", "香芋紫圆砖 · 绵密芋泥与珍珠", ToyCategory.SLIME, ShapeKind.TOAST,
            0.078f, 0.062f, 0.072f, "#C5A3FF", "#E5D3FF", "#9B6BDE", "#E3CBFF",
            shellRoughness = 0.38f, waxLayers = 1, brittleness = 0.95f, rebound = 0.5f,
            plasticity = 0.36f, stretch = 1.5f, filling = FillKind.PEARL,
        ),
        ToySpec(
            28, "蜂蜜柚子", "金黄蜜蜡壳 · 浓稠琥珀蜂蜜", ToyCategory.SLIME, ShapeKind.EGG,
            0.066f, 0.08f, 0.066f, "#FFB829", "#FFE07D", "#E68A00", "#FFC53D",
            shellRoughness = 0.22f, coreRoughness = 0.08f, shellOpacity = 0.9f, waxLayers = 2,
            brittleness = 1.1f, rebound = 0.35f, stretch = 2.0f, filling = FillKind.SYRUP,
        ),
        ToySpec(
            29, "拉丝芝士球", "奶黄芝士脆皮 · 超长拉丝芝士芯", ToyCategory.SLIME, ShapeKind.SPHERE,
            0.072f, 0.07f, 0.072f, "#FFD54A", "#FFF099", "#FFC81F", "#FFE45C",
            shellRoughness = 0.32f, coreRoughness = 0.12f, waxLayers = 2, brittleness = 1.05f,
            rebound = 0.38f, stretch = 2.2f, filling = FillKind.SYRUP,
        ),

        // ==================== 五、圣诞限定（4 款） ====================
        ToySpec(
            30, "圣诞平安果", "圣诞红金闪蜡壳 · 肉桂苹果酱爆浆", ToyCategory.XMAS, ShapeKind.APPLE,
            0.074f, 0.072f, 0.074f, "#D81E2C", "#FF5A4E", "#D93618", "#FFB03A",
            shellRoughness = 0.2f, coreRoughness = 0.1f, waxLayers = 3, brittleness = 1.2f,
            rebound = 0.9f, filling = FillKind.BURST, topping = ToppingKind.GOLD,
        ),
        ToySpec(
            31, "姜饼人", "糖霜姜饼脆皮 · 焦糖太妃流心", ToyCategory.XMAS, ShapeKind.GINGER,
            0.078f, 0.096f, 0.042f, "#B96A2E", "#FFF4DE", "#8F4318", "#D9822B",
            shellRoughness = 0.42f, coreRoughness = 0.1f, waxLayers = 2, brittleness = 1.35f,
            rebound = 1.0f, filling = FillKind.BURST, topping = ToppingKind.COCO,
        ),
        ToySpec(
            32, "热红酒流心", "圣诞陶瓷杯蜡壳 · 热红酒香橙浆", ToyCategory.XMAS, ShapeKind.MUG,
            0.068f, 0.078f, 0.068f, "#B51224", "#FFF5EA", "#7A1038", "#C72C48",
            shellRoughness = 0.24f, coreRoughness = 0.1f, waxLayers = 2, brittleness = 1.25f,
            rebound = 0.9f, filling = FillKind.BURST, topping = ToppingKind.GOLD,
        ),
        ToySpec(
            33, "雪花奶皮", "蓝白雪花薄脆奶皮 · 冰蓝炼乳流心", ToyCategory.XMAS, ShapeKind.DISC,
            0.082f, 0.048f, 0.082f, "#E8F4FF", "#8EC5FF", "#A8E4FF", "#FFFFFF",
            shellRoughness = 0.28f, coreRoughness = 0.1f, waxLayers = 2, brittleness = 1.35f,
            rebound = 0.75f, plasticity = 0.2f, filling = FillKind.GEL, topping = ToppingKind.COCO,
        ),
    )

    /** 根据 ID 查找玩具（找不到返回第一个）。 */
    fun byId(id: Int): ToySpec = ALL.firstOrNull { it.id == id } ?: ALL.first()

    /** DIY 淋蜡工坊可选软芯配方：名字、主色、副色、流体类型。 */
    data class CoreRecipe(val name: String, val coreHex: String, val coreHex2: String, val filling: FillKind)

    val CORE_RECIPES = listOf(
        CoreRecipe("芒果爆浆", "#FFB814", "#FF8F00", FillKind.BURST),
        CoreRecipe("咸蛋红油", "#FF7A14", "#FFB52E", FillKind.YOLK_OIL),
        CoreRecipe("草莓果酱", "#E62E52", "#FF7A96", FillKind.BURST),
        CoreRecipe("浓黑生巧", "#4A2416", "#7A3E20", FillKind.SYRUP),
        CoreRecipe("薄荷气泡", "#3ED6B8", "#C8FFF4", FillKind.BUBBLE),
        CoreRecipe("蓝莓星云", "#5A2BB8", "#C36BFF", FillKind.MARBLE),
        CoreRecipe("热红酒浆", "#7A1038", "#C72C48", FillKind.BURST),
        CoreRecipe("黑糖珍珠", "#8C5532", "#2B170E", FillKind.PEARL),
    )

    /** DIY 蜡壳颜色色板（名字 + HEX）。 */
    val WAX_COLORS = listOf(
        "珍珠白" to "#FFF6E8",
        "圣诞红" to "#D81E2C",
        "松枝绿" to "#2E8B57",
        "芒果黄" to "#FFC92E",
        "樱花粉" to "#FF9EC4",
        "可可棕" to "#5A2D18",
        "冰雾蓝" to "#8FD3F4",
        "葡萄紫" to "#9B6BDE",
    )
}


/** 玩具摆放/托举方式：默认自动跟手（左手托右手捏，单手则跟随单手）。 */
enum class PlacementMode(val label: String) {
    AUTO("自动跟手"),
    LEFT("左手托举"),
    RIGHT("右手托举"),
    FLOAT("悬浮摆放"),
}
