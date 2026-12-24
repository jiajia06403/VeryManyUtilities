package io.github.verymanyutilites.unstable

import io.github.verymanyutilites.VeryManyUtilitesAddon
import io.github.verymanyutilites.VmuKeys
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.SoundCategory
import org.bukkit.block.Container
import org.bukkit.damage.DamageSource
import org.bukkit.damage.DamageType
import org.bukkit.entity.Item
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask

/**
 * 不稳定金属锭的倒计时与爆炸判定（ExU 复古）。
 *
 * 任何来源的不稳定金属锭（合成、指南发放、容器取出、地面捡起）都会在被观测到时启动倒计时
 * （未计时的栈由 [UnstableMetals.arm] 补上 `fresh` 标记与基于 Unix 毫秒的到期时刻）：
 * - 到期仍未用掉 → 引爆；
 * - 合成后退出合成界面时仍持有 → 引爆；
 * - 丢掷在地上（无论是否已计时）→ 立即引爆；
 * - 在 10 秒内把它作为材料合成工具（原料被消耗）则安全。
 *
 * 扫描范围：在线玩家背包（含盔甲 / 副手）、光标与已加载掉落物每 5 tick 检查一次；
 * 已加载区块内的容器每 4 次检查（即每 20 tick）扫描一次。
 *
 * 爆炸不破坏任何方块，只在半径内造成无视护甲 / 抗性 / 无敌帧的 32767 点伤害。
 */
object UnstableExplosionManager : Listener {

    /** 容器扫描间隔（按 [checkExpired] 调用次数计，4 次即 20 tick）。 */
    private const val CONTAINER_SCAN_INTERVAL = 4

    private var task: BukkitTask? = null
    private var containerScanCounter = 0

    fun initialize(plugin: VeryManyUtilitesAddon) {
        task?.cancel()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
        containerScanCounter = 0
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { checkExpired() }, 5L, 5L)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        HandlerList.unregisterAll(this)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onDrop(event: PlayerDropItemEvent) {
        val item = event.itemDrop
        if (!UnstableMetals.isIngot(item.itemStack)) return
        event.isCancelled = true
        // 取消掉落后再引爆，避免原物品留在地上。
        item.remove()
        detonate(event.player.location)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onCloseInventory(event: InventoryCloseEvent) {
        val inventory = event.inventory
        if (inventory !is CraftingInventory && inventory.type != InventoryType.WORKBENCH &&
            inventory.type != InventoryType.CRAFTING
        ) return
        val player = event.player as? Player ?: return
        if (player.gameMode == GameMode.CREATIVE || player.gameMode == GameMode.SPECTATOR) return
        val matrix = (inventory as? CraftingInventory)?.matrix
        if (hasFreshIngot(player) || matrix?.any { UnstableMetals.isFreshIngot(it) } == true) {
            detonate(player.location)
        }
    }

    /**
     * 每 5 tick 检查在线玩家背包（含盔甲 / 副手）、光标与已加载掉落物中的不稳定金属，
     * 补计时或引爆；已加载区块内的容器每 [CONTAINER_SCAN_INTERVAL] 次检查扫描一次。
     */
    private fun checkExpired() {
        val now = System.currentTimeMillis()
        for (player in Bukkit.getOnlinePlayers()) {
            if (player.gameMode == GameMode.CREATIVE || player.gameMode == GameMode.SPECTATOR) continue
            checkPlayer(player, now)
        }

        for (world in Bukkit.getWorlds()) {
            for (entity in world.entities) {
                if (entity !is Item || entity.isDead) continue
                val stack = entity.itemStack
                if (!UnstableMetals.isIngot(stack)) continue
                // 未计时的掉落物（容器破坏 / 命令 / 其他插件生成等）同样开始倒计时。
                val armed = UnstableMetals.arm(stack)
                if (armed !== stack) {
                    entity.itemStack = armed
                    continue
                }
                if (now < UnstableMetals.expiresAt(armed)) continue
                entity.remove()
                detonate(entity.location)
            }
        }

        containerScanCounter++
        if (containerScanCounter >= CONTAINER_SCAN_INTERVAL) {
            containerScanCounter = 0
            checkContainers(now)
        }
    }

    /**
     * 扫描玩家背包（含盔甲 / 副手）与光标：
     * 未计时的金属锭（指南发放 / 容器取出 / 捡起）写入到期时刻；已到期的先移除再引爆。
     */
    private fun checkPlayer(player: Player, now: Long) {
        // 必须用 setItem 写回玩家背包（storageContents 是副本，改它不会生效）。
        val inventory = player.inventory
        for (slot in 0 until inventory.size) {
            val stack = inventory.getItem(slot) ?: continue
            if (!UnstableMetals.isIngot(stack)) continue
            val armed = UnstableMetals.arm(stack)
            if (armed !== stack) {
                inventory.setItem(slot, armed)
                continue
            }
            if (now < UnstableMetals.expiresAt(armed)) continue
            inventory.setItem(slot, null)
            detonate(player.location)
            return
        }

        val cursor = player.itemOnCursor
        if (!UnstableMetals.isIngot(cursor)) return
        val armed = UnstableMetals.arm(cursor)
        if (armed !== cursor) {
            player.setItemOnCursor(armed)
            return
        }
        if (now >= UnstableMetals.expiresAt(armed)) {
            player.setItemOnCursor(null)
            detonate(player.location)
        }
    }

    /**
     * 扫描已加载区块内所有容器（箱子、漏斗、潜影盒等）：
     * 未计时的金属锭写入到期时刻并写回；已到期的移除，并在该容器位置引爆一次
     * （同一容器内多个到期锭只引爆一次）。容器物品栏即方块实体本体，用 setItem 写回即可生效。
     */
    private fun checkContainers(now: Long) {
        val explosions = ArrayList<Location>()
        for (world in Bukkit.getWorlds()) {
            for (chunk in world.loadedChunks) {
                for (state in chunk.tileEntities) {
                    val container = state as? Container ?: continue
                    val inventory = container.inventory
                    var expired = false
                    for (slot in 0 until inventory.size) {
                        val stack = inventory.getItem(slot) ?: continue
                        if (!UnstableMetals.isIngot(stack)) continue
                        val armed = UnstableMetals.arm(stack)
                        if (armed !== stack) {
                            inventory.setItem(slot, armed)
                            continue
                        }
                        if (now < UnstableMetals.expiresAt(armed)) continue
                        inventory.setItem(slot, null)
                        expired = true
                    }
                    if (expired) {
                        explosions.add(container.location.clone().add(0.5, 0.5, 0.5))
                    }
                }
            }
        }
        // 扫描结束后统一引爆，避免遍历中途产生副作用。
        for (location in explosions) detonate(location)
    }

    /** 背包全部槽位（含盔甲 / 副手）与光标上是否存在刚合成（fresh）的不稳定金属锭。 */
    private fun hasFreshIngot(player: Player): Boolean {
        val inventory = player.inventory
        for (slot in 0 until inventory.size) {
            if (UnstableMetals.isFreshIngot(inventory.getItem(slot))) return true
        }
        return UnstableMetals.isFreshIngot(player.itemOnCursor)
    }

    /** 引爆：不破坏方块，半径内必杀。 */
    fun detonate(location: Location) {
        val world = location.world
        val settings = UnstableConfig.settings
        world.spawnParticle(Particle.EXPLOSION_EMITTER, location, 8, 0.4, 0.4, 0.4, 0.1)
        world.playSound(location, Sound.ENTITY_GENERIC_EXPLODE, SoundCategory.BLOCKS, 1.0f, 0.7f)

        val entities = world.getNearbyLivingEntities(location, settings.blastRadius)
        for (entity in entities) {
            if (!canBeDamaged(entity)) continue
            val source = DamageSource.builder(DamageType.GENERIC_KILL)
                .withDamageLocation(location)
                .build()
            // 与创造锥刺一致：多次尝试压过无敌帧 / 免疫效果。
            for (attempt in 0 until 8) {
                if (entity.isDead || !entity.isValid) break
                val before = entity.health
                entity.noDamageTicks = 0
                entity.damage(settings.blastDamage, source)
                if (entity.health < before) break
            }
        }
    }

    private fun canBeDamaged(entity: LivingEntity): Boolean {
        if (entity.isDead || !entity.isValid) return false
        if (entity is Player && (!entity.isOnline || entity.gameMode == GameMode.CREATIVE ||
                entity.gameMode == GameMode.SPECTATOR)
        ) return false
        return true
    }

    /** 工具合成时清理 leftover 中残留的 fresh 标记，避免误爆。 */
    fun clearFresh(stack: ItemStack): ItemStack {
        if (!UnstableMetals.isFreshIngot(stack)) return stack
        val copy = stack.clone()
        copy.editPersistentDataContainer { it.remove(VmuKeys.UNSTABLE_FRESH) }
        return copy
    }
}
