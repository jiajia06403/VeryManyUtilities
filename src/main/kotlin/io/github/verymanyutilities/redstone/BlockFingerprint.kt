package io.github.verymanyutilities.redstone

import io.papermc.paper.block.TileStateInventoryHolder
import io.papermc.paper.registry.RegistryAccess
import io.papermc.paper.registry.RegistryKey
import org.bukkit.block.Banner
import org.bukkit.block.Beacon
import org.bukkit.block.Beehive
import org.bukkit.block.BlockState
import org.bukkit.block.BrewingStand
import org.bukkit.block.Campfire
import org.bukkit.block.ChiseledBookshelf
import org.bukkit.block.Crafter
import org.bukkit.block.CreatureSpawner
import org.bukkit.block.DecoratedPot
import org.bukkit.block.Furnace
import org.bukkit.block.Hopper
import org.bukkit.block.Jukebox
import org.bukkit.block.Lectern
import org.bukkit.block.Sign
import org.bukkit.block.Skull
import org.bukkit.block.sign.Side
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack

/**
 * 把方块实体（TileEntity）中能通过 Bukkit API 读到的数据追加到高级 BUD 的指纹字符串。
 *
 * 覆盖范围：
 * - 物品栏内容：箱子 / 陷阱箱 / 木桶 / 潜影盒 / 漏斗 / 发射器 / 投掷器（`Container`），
 *   以及熔炉、酿造台、唱片机、讲台、雕纹书架、合成器、饰纹陶罐、书架等；
 *   Paper 26.3 中 `Container` 不再包含后几者，因此统一用它们的共同接口 `TileStateInventoryHolder`。
 *   物品栏通过 `ItemStack.serializeItemsAsBytes` 序列化为字节（包含数量与全部物品组件），
 *   再按 ISO-8859-1 无损转成字符串参与比较；
 * - 熔炉类：`burnTime` / `cookTime` / `cookTimeTotal` / `cookSpeedMultiplier`；
 * - 酿造台：`brewingTime` / `recipeBrewTime` / `fuelLevel`；
 * - 唱片机：`isPlaying` / `playing`（唱片物品本身已在物品栏内）；
 * - 讲台：`page`（书的内容已在物品栏内）；
 * - 雕纹书架：`lastInteractedSlot`（书本物品在物品栏内）；
 * - 合成器：`craftingTicks` / `isTriggered` / 9 个槽位的禁用状态（物品在物品栏内）；
 * - 饰纹陶罐：四面陶片图案（物品在物品栏内）；
 * - 营火：`Campfire` 未实现 `TileStateInventoryHolder`，单独读取物品与每个槽位的 `cookTime` / `cookTimeTotal`；
 * - 告示牌：正反两面的文字、发光、颜色与蜡封状态；
 * - 旗帜：底色与全部图案（图案类型 + 颜色）；
 * - 信标：信标等级、主 / 副效果、效果范围；
 * - 蜂巢 / 蜂箱：内部蜜蜂数量与镇静状态（蜂蜜等级属于方块状态，已由 `blockData` 覆盖）；
 * - 漏斗：`transferCooldown`（每次吸取 / 输送物品时变化）；
 * - 刷怪笼：生物类型、延迟、触发距离、生成范围；
 * - 生物头颅：皮肤档案名称 / UUID / 属性数量（皮肤变化）。
 *
 * 未覆盖（Bukkit API 取不到或属于纯视觉状态，按需求跳过）：命令方块、结构方块等；这些方块的状态变化
 * 若伴随 `blockData` 变化仍会被指纹捕获。
 */
internal fun appendBlockEntityState(sb: StringBuilder, state: BlockState) {
    if (state is TileStateInventoryHolder) {
        sb.append("|inv=").append(inventoryFingerprint(state.inventory))
    }
    if (state is Campfire) {
        val items = arrayOfNulls<ItemStack>(state.size)
        for (i in 0 until state.size) {
            items[i] = state.getItem(i)
            sb.append("|cf").append(i).append('=')
                .append(state.getCookTime(i)).append(',').append(state.getCookTimeTotal(i))
        }
        sb.append("|cfi=").append(encode(ItemStack.serializeItemsAsBytes(items)))
    }
    if (state is Furnace) {
        sb.append("|furnace=")
            .append(state.burnTime).append(',')
            .append(state.cookTime).append(',')
            .append(state.cookTimeTotal).append(',')
            .append(state.cookSpeedMultiplier)
    }
    if (state is BrewingStand) {
        sb.append("|brew=")
            .append(state.brewingTime).append(',')
            .append(state.recipeBrewTime).append(',')
            .append(state.fuelLevel)
    }
    if (state is Jukebox) {
        sb.append("|juke=").append(state.isPlaying).append(',').append(state.playing.name)
    }
    if (state is Lectern) {
        sb.append("|lectern=").append(state.page)
    }
    if (state is ChiseledBookshelf) {
        sb.append("|shelf=").append(state.lastInteractedSlot)
    }
    if (state is Crafter) {
        sb.append("|crafter=").append(state.craftingTicks).append(',').append(state.isTriggered).append(',')
        for (slot in 0..8) {
            sb.append(if (state.isSlotDisabled(slot)) '1' else '0')
        }
    }
    if (state is DecoratedPot) {
        // 四面陶片：Map 的迭代顺序由 Side 枚举固定，指纹稳定。
        sb.append("|pot=").append(
            state.sherds.entries.joinToString(",") { "${it.key.name}=${it.value.name}" }
        )
    }
    if (state is Sign) {
        for (side in SIDES) {
            val signSide = state.getSide(side)
            sb.append("|sign").append(side.name).append('=')
                .append(signSide.lines().joinToString("\u0001"))
                .append(',').append(signSide.isGlowingText)
                .append(',').append(signSide.color?.name)
        }
        sb.append("|signwaxed=").append(state.isWaxed)
    }
    if (state is Banner) {
        sb.append("|banner=").append(state.baseColor.name)
        for (pattern in state.patterns) {
            // PatternType 的 key() / getKey() 在 Paper 26.3 已弃用，改用 RegistryAccess 获取 key。
            sb.append(',')
                .append(RegistryAccess.registryAccess().getRegistry(RegistryKey.BANNER_PATTERN).getKey(pattern.pattern))
                .append(':').append(pattern.color.name)
        }
    }
    if (state is Beacon) {
        sb.append("|beacon=")
            .append(state.tier).append(',')
            .append(state.primaryEffect?.type?.key).append(',')
            .append(state.secondaryEffect?.type?.key).append(',')
            .append(state.effectRange)
    }
    if (state is Beehive) {
        sb.append("|hive=").append(state.entityCount).append(',').append(state.isSedated)
    }
    if (state is Hopper) {
        sb.append("|hopper=").append(state.transferCooldown)
    }
    if (state is CreatureSpawner) {
        sb.append("|spawner=")
            .append(state.spawnedType?.name).append(',')
            .append(state.delay).append(',')
            .append(state.requiredPlayerRange).append(',')
            .append(state.spawnRange)
    }
    if (state is Skull) {
        val profile = state.profile
        sb.append("|skull=")
            .append(profile?.name()).append(',')
            .append(profile?.uuid()).append(',')
            .append(profile?.properties()?.size)
    }
}

private val SIDES = arrayOf(Side.FRONT, Side.BACK)

private fun inventoryFingerprint(inventory: Inventory): String {
    val contents = inventory.contents
    return try {
        encode(ItemStack.serializeItemsAsBytes(contents))
    } catch (e: Exception) {
        // 极少数自定义物品栏在序列化时异常：退化为槽位数与物品类型 / 数量摘要，至少能检测增删与数量变化。
        buildString {
            append("fallback:").append(contents.size)
            for (item in contents) {
                if (item == null || item.isEmpty) {
                    append(",0")
                } else {
                    append(',').append(item.type.name).append('x').append(item.amount)
                }
            }
        }
    }
}

/** 字节数组按 ISO-8859-1 无损映射为字符串（1 字节 = 1 字符），便于直接放进指纹比较。 */
internal fun encode(bytes: ByteArray): String = String(bytes, Charsets.ISO_8859_1)
