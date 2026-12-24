package io.github.verymanyutilities.unstable

import io.github.verymanyutilities.VeryManyUtilitiesAddon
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
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.world.EntitiesLoadEvent
import org.bukkit.event.world.EntitiesUnloadEvent
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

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
 * 扫描范围：在线玩家背包（含盔甲 / 副手）与光标每 5 tick 检查一次；
 * 地面掉落物通过 [ItemSpawnEvent] + [EntitiesLoadEvent] 事件跟踪（插件启用时一次性扫描
 * 已加载世界的掉落物兜底），在每 5 tick 的周期检查中只遍历被跟踪的掉落物 UUID，
 * 不再全量遍历世界实体；已加载区块内的容器每 4 次检查（即每 20 tick）扫描一次。
 *
 * 爆炸不破坏任何方块，只在半径内造成无视护甲 / 抗性 / 无敌帧的 32767 点伤害。
 */
object UnstableExplosionManager : Listener {

    /** 容器扫描间隔（按 [checkExpired] 调用次数计，4 次即 20 tick）。 */
    private const val CONTAINER_SCAN_INTERVAL = 4

    private var task: BukkitTask? = null
    private var containerScanCounter = 0

    /** 被跟踪的不稳定金属锭掉落物实体 UUID（由生成 / 区块加载事件维护，卸载或失效时移除）。 */
    private val trackedItems: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    fun initialize(plugin: VeryManyUtilitiesAddon) {
        task?.cancel()
        HandlerList.unregisterAll(this)
        plugin.server.pluginManager.registerEvents(this, plugin)
        containerScanCounter = 0
        trackedItems.clear()
        // 启用时一次性扫描已加载世界的掉落物兜底，此后全靠事件维护。
        for (world in Bukkit.getWorlds()) {
            for (entity in world.getEntitiesByClass(Item::class.java)) {
                if (UnstableMetals.isIngot(entity.itemStack)) {
                    trackedItems.add(entity.uniqueId)
                }
            }
        }
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { checkExpired() }, 5L, 5L)
    }

    fun shutdown() {
        task?.cancel()
        task = null
        trackedItems.clear()
        HandlerList.unregisterAll(this)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onDrop(event: PlayerDropItemEvent) {
        val item = event.itemDrop
        val stack = item.itemStack
        if (!UnstableMetals.isIngot(stack)) return
        event.isCancelled = true
        // 取消掉落后再引爆，避免原物品留在地上。
        item.remove()
        // 生存模式服务端在触发事件前已把物品移出快捷栏；创造模式走创造槽位包，
        // 取消事件不会清掉服务端槽位，需手动移除，否则金属锭会留在背包里。
        if (event.player.gameMode == GameMode.CREATIVE) {
            consumeIngot(event.player, stack)
        }
        detonate(event.player.location)
    }

    /** 从玩家背包移除与 [dropped] 匹配的一个不稳定金属锭（找不到时退而移除首个金属锭）。 */
    private fun consumeIngot(player: Player, dropped: ItemStack) {
        val inventory = player.inventory
        var fallback = -1
        for (slot in 0 until inventory.size) {
            val stack = inventory.getItem(slot) ?: continue
            if (!UnstableMetals.isIngot(stack)) continue
            if (stack.isSimilar(dropped)) {
                inventory.setItem(slot, null)
                return
            }
            if (fallback == -1) fallback = slot
        }
        if (fallback != -1) inventory.setItem(fallback, null)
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

    /** 掉落物生成时纳入跟踪；计时与引爆统一交给 [checkExpired] 周期处理。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onItemSpawn(event: ItemSpawnEvent) {
        if (UnstableMetals.isIngot(event.entity.itemStack)) {
            trackedItems.add(event.entity.uniqueId)
        }
    }

    /** 区块加载（含实体随区块进入世界）时，把已有的不稳定金属锭掉落物纳入跟踪。 */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onEntitiesLoad(event: EntitiesLoadEvent) {
        for (entity in event.entities) {
            if (entity is Item && entity.isValid && UnstableMetals.isIngot(entity.itemStack)) {
                trackedItems.add(entity.uniqueId)
            }
        }
    }

    /** 区块卸载时移除被卸载实体的跟踪记录，避免集合无限增长。 */
    @EventHandler(priority = EventPriority.MONITOR)
    fun onEntitiesUnload(event: EntitiesUnloadEvent) {
        for (entity in event.entities) {
            if (entity is Item) {
                trackedItems.remove(entity.uniqueId)
            }
        }
    }

    /**
     * 每 5 tick 检查在线玩家背包（含盔甲 / 副手）与光标、以及被跟踪的地面掉落物中的不稳定金属，
     * 补计时或引爆；已加载区块内的容器每 [CONTAINER_SCAN_INTERVAL] 次检查扫描一次。
     */
    private fun checkExpired() {
        val now = System.currentTimeMillis()
        for (player in Bukkit.getOnlinePlayers()) {
            if (player.gameMode == GameMode.CREATIVE || player.gameMode == GameMode.SPECTATOR) continue
            checkPlayer(player, now)
        }

        // 掉落物仅遍历被事件跟踪的 UUID（弱一致迭代器，期间发生的事件增删是安全的）。
        val it = trackedItems.iterator()
        while (it.hasNext()) {
            val id = it.next()
            val entity = Bukkit.getEntity(id)
            if (entity !is Item || entity.isDead || !entity.isValid) {
                // 已消失 / 失效 / 不在已加载世界中的掉落物直接丢弃跟踪。
                it.remove()
                continue
            }
            val stack = entity.itemStack
            if (!UnstableMetals.isIngot(stack)) {
                it.remove()
                continue
            }
            // 未计时的掉落物（容器破坏 / 命令 / 其他插件生成等）同样开始倒计时。
            val armed = UnstableMetals.arm(stack)
            if (armed !== stack) {
                entity.itemStack = armed
                continue
            }
            if (now < UnstableMetals.expiresAt(armed)) continue
            val location = entity.location
            // 先移出跟踪再引爆，避免引爆引发的实体移除影响迭代。
            it.remove()
            entity.remove()
            detonate(location)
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
}
