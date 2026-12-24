package io.github.verymanyutilities.castle

import io.github.pylonmc.rebar.block.context.BlockCreateContext
import io.github.pylonmc.rebar.i18n.RebarArgument
import io.github.pylonmc.rebar.item.ItemTypeWrapper
import io.github.pylonmc.rebar.item.RebarItemSchema
import io.github.pylonmc.rebar.item.builder.ItemStackBuilder
import io.github.pylonmc.rebar.recipe.ingredient.ItemChoice
import io.github.pylonmc.rebar.registry.RebarRegistry
import io.github.verymanyutilities.VmuKeys
import io.github.verymanyutilities.VeryManyUtilitiesAddon
import io.papermc.paper.datacomponent.DataComponentTypes
import net.kyori.adventure.text.Component
import org.bukkit.Axis
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.block.BlockFace
import org.bukkit.block.data.BlockData
import org.bukkit.block.data.Directional
import org.bukkit.block.data.Orientable
import org.bukkit.block.data.Rotatable
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataType

/**
 * 城堡门框架与「任意完整方块」填充变体的集中处理（参照 RebarIllumination 的 `LampVariants`）。
 *
 * 同一 Rebar 物品 / 方块 key（[VmuKeys.CASTLE_DOOR_FRAME]）承载所有变体，
 * 填充方块由物品 / 方块 PDC 的 [VmuKeys.CASTLE_DOOR_FILL] 决定：
 * - 无该键：空框架，物理方块为 [FRAME_MATERIAL]；
 * - 有该键：完整填充，物理方块直接切换为对应方块材质，物品显示名拼接该方块的本地化名称。
 */
object CastleDoorVariants {

    /** 空框架的基础材质（物品与方块注册材质必须一致）。 */
    val FRAME_MATERIAL: Material = Material.IRON_BLOCK

    /**
     * 可作为填充物的「完整方块」集合：有对应物品形态、有碰撞且碰撞箱恰好为 1×1×1 的方块。
     *
     * 用碰撞箱判定而非 `isOccluding`，这样玻璃 / 荧石 / 海晶灯 / 树叶等完整方块也允许填入，
     * 而台阶、楼梯、栅栏、门、地毯、流体、箱子等非完整方块会被排除。
     */
    val FULL_CUBE_MATERIALS: Set<Material> by lazy { resolveFullCubeMaterials() }

    /** stack 是否为城堡门框架或任意填充后的城堡门。 */
    fun isDoorStack(stack: ItemStack?): Boolean {
        val key = RebarItemSchema.fromStack(stack)?.key ?: return false
        return key == VmuKeys.CASTLE_DOOR_FRAME
    }

    /** stack 是否为可作为填充物的原版完整方块（排除同样是完整方块材质的 Rebar 物品，例如城堡门本身）。 */
    fun isFullCubeBlockStack(stack: ItemStack?): Boolean {
        if (stack == null || stack.isEmpty) return false
        if (stack.type !in FULL_CUBE_MATERIALS) return false
        return RebarItemSchema.fromStack(stack) == null
    }

    /** 读取物品 PDC 中填入的方块。 */
    fun fillOf(stack: ItemStack?): Material? =
        stack?.persistentDataContainer
            ?.get(VmuKeys.CASTLE_DOOR_FILL, PersistentDataType.STRING)
            ?.let { Material.matchMaterial(it) }
            ?.takeIf { it in FULL_CUBE_MATERIALS }

    /** 注册期模板（空框架）：与运行时变体共用 [variantize]，保证组件逐字段一致。 */
    fun baseTemplate(base: ItemStack): ItemStack = variantize(base, null)

    /** 空框架物品。 */
    fun frameStack(): ItemStack? =
        RebarRegistry.ITEMS[VmuKeys.CASTLE_DOOR_FRAME]?.createNewItemStack()

    /** 指定填充方块的城堡门物品；fill 为 null 时即空框架。 */
    fun stack(fill: Material?): ItemStack? {
        val base = frameStack() ?: return null
        return variantize(base, fill?.takeIf { it in FULL_CUBE_MATERIALS })
    }

    /** 物品 / WAILA 显示名：空框架用通用名，填充后拼接方块本地化名称。 */
    fun displayName(fill: Material?): Component =
        if (fill == null) {
            Component.translatable(FRAME_NAME_KEY)
        } else {
            Component.translatable(FILLED_NAME_KEY, blockArgument(fill))
        }

    /**
     * 填充方块对应的 Rebar 占位符参数。
     *
     * Rebar 的翻译器只处理 `%name%` 形式的命名占位符（且参数必须是 [RebarArgument]），
     * 不支持 Adventure 的 `%s` 位置参数 —— 用 `%s` 会原样显示在物品名与 lore 里。
     */
    fun blockArgument(fill: Material): RebarArgument =
        RebarArgument.of(BLOCK_PLACEHOLDER, blockNameComponent(fill))

    /** 填入方块朝向状态（BlockData 字符串）的持久化 key，存放在方块 PDC。 */
    val FILL_STATE_KEY: NamespacedKey =
        NamespacedKey(VmuKeys.CASTLE_DOOR_FILL.namespace, "castle_door_fill_state")

    /**
     * 按玩家放置时的朝向计算填入方块的 BlockData（序列化字符串）。
     *
     * 只对带朝向属性的完整方块（原木/柱子/玄武岩等 `Orientable`、熔炉/釉陶等 `Directional`、
     * 活塞/侦测器等可竖直朝向的 `Directional`）返回状态；无朝向方块返回 null。
     * 规则对齐原版放置：
     * - `Orientable`（原木等）：沿点击面的轴向；点击面未知时保持默认 Y 轴；
     * - `Directional`：水平朝向方块朝向玩家（[BlockCreateContext.facing] 已是视线反向），
     *   可竖直朝向的方块按视线俯仰取 [BlockCreateContext.facingVertical]；
     * - 其余 `Rotatable`：按水平朝向。
     */
    fun placementState(material: Material?, context: BlockCreateContext): String? {
        if (material == null) return null
        val place = context as? BlockCreateContext.PlayerPlace ?: return null
        val data = material.createBlockData()
        val clickedFace = runCatching { place.block.getFace(place.event.blockAgainst) }
            .getOrNull()
            ?.takeIf { it in FACE_DIRECTIONS }

        var oriented = false
        if (data is Orientable) {
            val axis = clickedFace?.let(::faceAxis) ?: Axis.Y
            if (axis in data.axes) data.axis = axis
            oriented = data.axes.size > 1
        }
        if (data is Directional) {
            val vertical = BlockFace.UP in data.faces || BlockFace.DOWN in data.faces
            val desired = if (vertical) context.facingVertical else context.facing
            if (desired in data.faces) {
                data.facing = desired
                oriented = true
            }
        }
        if (data is Rotatable) {
            data.rotation = context.facing
            oriented = true
        }
        return if (oriented) data.getAsString(false) else null
    }

    private fun faceAxis(face: BlockFace): Axis = when (face) {
        BlockFace.EAST, BlockFace.WEST -> Axis.X
        BlockFace.UP, BlockFace.DOWN -> Axis.Y
        else -> Axis.Z
    }

    private val FACE_DIRECTIONS = setOf(
        BlockFace.NORTH,
        BlockFace.SOUTH,
        BlockFace.EAST,
        BlockFace.WEST,
        BlockFace.UP,
        BlockFace.DOWN,
    )

    /** 匹配任意城堡门（框架 / 已填充）的配方原料选择器，忽略 PDC 变体差异。 */
    fun anyDoorChoice(): ItemChoice? {
        val builder = ItemChoice.builder()
        val main = RebarRegistry.ITEMS[VmuKeys.CASTLE_DOOR_FRAME] ?: return null
        builder.addFuzzy(ItemTypeWrapper(main))
        return builder.build()
    }

    /** 匹配任意完整方块（原版物品）的配方原料选择器。 */
    fun anyFullCubeChoice(): ItemChoice =
        ItemChoice.builder().apply {
            FULL_CUBE_MATERIALS.forEach { addFuzzy(ItemTypeWrapper.Vanilla(it)) }
        }.build()

    /** 施加填充变体：PDC + ITEM_MODEL + 拼接名称 + lore。 */
    private fun variantize(base: ItemStack, fill: Material?): ItemStack =
        ItemStackBuilder.copyOf(base)
            .editPdc { pdc ->
                if (fill == null) {
                    pdc.remove(VmuKeys.CASTLE_DOOR_FILL)
                } else {
                    pdc.set(VmuKeys.CASTLE_DOOR_FILL, PersistentDataType.STRING, fill.name)
                }
            }
            .set(DataComponentTypes.ITEM_MODEL, (fill ?: FRAME_MATERIAL).key)
            .name(displayName(fill))
            .clearLore()
            .lore(
                buildList {
                    add(Component.translatable(LORE_KEY))
                    if (fill != null) {
                        add(Component.translatable(FILL_LORE_KEY, blockArgument(fill)))
                    }
                }
            )
            .build()

    /** 方块的本地化名称组件（按玩家语言渲染，如「石英块」/「Quartz Block」）。 */
    private fun blockNameComponent(material: Material): Component =
        material.asBlockType()?.let { Component.translatable(it) }
            ?: Component.translatable(material.key.toString())

    private fun resolveFullCubeMaterials(): Set<Material> {
        val world = Bukkit.getWorlds().firstOrNull()
        val origin = world?.let { Location(it, 0.0, 0.0, 0.0) }
        return Material.entries.filter { material ->
            if (!material.isBlock || material.asItemType() == null) return@filter false
            val blockType = material.asBlockType() ?: return@filter false
            if (!blockType.hasCollision()) return@filter false
            // 正常启动时世界已加载，可精确检查碰撞箱；若此时尚无世界说明调用时机过早，
            // 只能退化为不透明方块判定（会漏掉玻璃 / 树叶等透明完整方块），记录警告便于排查。
            if (origin == null) {
                VeryManyUtilitiesAddon.instance.logger.warning(
                    "解析城堡门完整方块集合时世界尚未加载，透明完整方块将暂时不可用"
                )
                return@filter blockType.isOccluding
            }
            runCatching {
                val boxes = material.createBlockData().getCollisionShape(origin).boundingBoxes
                boxes.size == 1 && boxes.single().let { box ->
                    box.minX <= EPS && box.minY <= EPS && box.minZ <= EPS &&
                        box.maxX >= 1.0 - EPS && box.maxY >= 1.0 - EPS && box.maxZ >= 1.0 - EPS
                }
            }.getOrDefault(false)
        }.toSet()
    }

    private const val EPS = 1.0e-4
    private const val BLOCK_PLACEHOLDER = "block"
    private const val FRAME_NAME_KEY = "verymanyutilities.item.castle_door_frame.name"
    private const val LORE_KEY = "verymanyutilities.item.castle_door_frame.lore"
    private const val FILLED_NAME_KEY = "verymanyutilities.item.castle_door.filled_name"
    private const val FILL_LORE_KEY = "verymanyutilities.item.castle_door.fill_lore"
}
