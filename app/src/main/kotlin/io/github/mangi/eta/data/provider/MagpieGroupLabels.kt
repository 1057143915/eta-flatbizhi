package io.github.mangi.eta.data.provider

/**
 * Magpie 分组与供应商的中文显示名。
 *
 * Magpie 网关按模型 id 前缀把模型分成若干路由组，组名是上游渠道的英文代号（raccoon、eazydata…），
 * 直接显示在供应商列表里看不懂，这里给一份中文对照；未收录的组走兜底，保证以后新增渠道也不会空白。
 *
 * 只影响展示：数据库里存的仍是原始组名，provider id 仍是 `magpie-<group>`，导出与同步逻辑不受影响。
 */
internal object MagpieGroupLabels {

    /** 内置的本机 Magpie 供应商（`local-magpie`）在模型选择面板里的显示名。 */
    const val LOCAL_MAGPIE_ID = "local-magpie"

    /** 组名（小写）到中文显示名。 */
    private val LABELS = mapOf(
        // 聚合 / 自建站
        "group" to "分组汇总",
        "custom" to "自定义渠道",
        "autoclaw-cn" to "自动爪·国内",
        "apifuli" to "Apifuli",
        "omniai" to "OmniAI",
        "dshapi-jailbreak" to "越狱站",
        "dshapi-unfiltered" to "无审查站",
        "hundred-milion-seek" to "亿级算力·免费",
        "minimax-code" to "MiniMax 编程",
        "officeace" to "办公助手",
        "breeze" to "微风语音",
        "txhy-translate" to "混元翻译",
        "workbuddy" to "工作伙伴",
        "zcode" to "Z 编码",
        "trae-cn" to "Trae 国内站",
        // 国内站
        "agnes-cn-plugin" to "Agnes 国内站",
        "qwenapp" to "通义千问",
        "qwenwork" to "千问办公",
        "keyruo" to "可可数据",
        "eazydata" to "易数据",
        "dtmaas" to "数韬模型",
        "codearts" to "华为码道",
        // 国际站 / 海外中转
        "agnes-ai" to "Agnes 国际站",
        "raccoon" to "浣熊国际站",
        "openrouter" to "OpenRouter 聚合",
        "aws-quick" to "AWS 快线",
        "6-3" to "GPT-6.3 专线",
    )

    /** 分组的中文名；没收录的组原样返回并首字母大写。 */
    fun of(group: String): String {
        val key = group.trim().lowercase()
        LABELS[key]?.let { return it }
        return key.replaceFirstChar { it.uppercaseChar() }
    }

    /** 是否本 fork 生成的 Magpie 分组供应商（`magpie-<group>`）。 */
    fun isGroupProviderId(id: String): Boolean = id.startsWith(MagpieGroupImporter.PREFIX)

    /**
     * 供应商在界面上的显示名：分组供应商查中文表，其它原样返回。
     */
    fun displayNameOf(providerId: String, rawName: String): String {
        if (providerId.equals(LOCAL_MAGPIE_ID, ignoreCase = true)) return "本机 Magpie · 全部模型"
        if (!isGroupProviderId(providerId)) return rawName
        val group = rawName.removePrefix("mg·").trim().ifBlank {
            providerId.removePrefix(MagpieGroupImporter.PREFIX)
        }
        return of(group)
    }
}
