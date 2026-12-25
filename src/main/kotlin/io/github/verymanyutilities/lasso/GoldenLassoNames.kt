package io.github.verymanyutilities.lasso

import io.github.verymanyutilities.VeryManyUtilitiesAddon
import org.bukkit.configuration.file.YamlConfiguration
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.logging.Level

/**
 * 黄金套索在合成台随机命名时使用的名字池。
 *
 * 名字列表放在本插件自己的语言文件里（管理员可改）：
 * - 中文：`lang/zh_CN.yml` → `message.golden_lasso.random_names_zh`
 * - 英文：`lang/en.yml` → `message.golden_lasso.random_names_en`
 *
 * 玩家客户端语言以 `zh` 开头时用中文池，其余语言用英文池；读不到语言文件或列表为空时退回下面的内置兜底池
 * （兜底池只是保险，正常情况下中英文玩家拿到的都是各自语言文件里的名字）。
 */
internal object GoldenLassoNames {

    private const val ZH_RESOURCE = "lang/zh_CN.yml"
    private const val EN_RESOURCE = "lang/en.yml"
    private const val ZH_PATH = "message.golden_lasso.random_names_zh"
    private const val EN_PATH = "message.golden_lasso.random_names_en"

    /** 代码内置兜底：中文名池（与 `lang/zh_CN.yml` 的默认列表保持一致）。 */
    private val FALLBACK_ZH = listOf(
        "大壮", "咪咪", "旺财", "来福", "小花", "团子",
        "豆豆", "球球", "毛毛", "阿黄", "小黑", "雪球",
        "元宝", "汤圆", "布丁", "土豆", "馒头", "麻薯",
        "芝麻", "可乐", "奶昔", "糯米", "将军", "大王",
    )

    /** 代码内置兜底：英文名池（与 `lang/en.yml` 的默认列表保持一致）。 */
    private val FALLBACK_EN = listOf(
        "Bella", "Max", "Mittens", "Luna", "Charlie", "Daisy",
        "Milo", "Lucy", "Rocky", "Coco", "Oliver", "Simba",
        "Nala", "Peanut", "Biscuit", "Waffles", "Mochi", "Pickles",
        "Buttons", "Honey", "Oreo", "Pepper", "Teddy", "Winnie",
    )

    private val zhPool: List<String> by lazy { readPool(ZH_RESOURCE, ZH_PATH, FALLBACK_ZH) }
    private val enPool: List<String> by lazy { readPool(EN_RESOURCE, EN_PATH, FALLBACK_EN) }

    /** 按玩家客户端语言取一个随机名字（`zh*` → 中文池，其余 → 英文池）。 */
    fun randomName(locale: Locale): String {
        val pool = if (locale.language.equals("zh", ignoreCase = true)) zhPool else enPool
        return pool.random()
    }

    private fun readPool(resource: String, path: String, fallback: List<String>): List<String> {
        val plugin = VeryManyUtilitiesAddon.instance
        return try {
            val names = plugin.getResource(resource)?.use { stream ->
                val yaml = YamlConfiguration()
                yaml.load(InputStreamReader(stream, StandardCharsets.UTF_8))
                yaml.getStringList(path).map { it.trim() }.filter { it.isNotEmpty() }
            }.orEmpty()
            if (names.isEmpty()) {
                plugin.logger.warning("[GoldenLasso] $resource 中缺少 $path（或列表为空），随机命名改用内置兜底名字池")
                fallback
            } else {
                names
            }
        } catch (e: Exception) {
            plugin.logger.log(Level.WARNING, "[GoldenLasso] 读取 $resource 的 $path 失败，随机命名改用内置兜底名字池", e)
            fallback
        }
    }
}
