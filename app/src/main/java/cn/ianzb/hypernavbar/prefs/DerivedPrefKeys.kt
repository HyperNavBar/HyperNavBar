package cn.ianzb.hypernavbar.prefs

import cn.ianzb.hypernavbar.hook.prefs.HookKeys

/**
 * 规则发布 / 作用域流程写入的派生偏好键。
 *
 * 这些值不属于用户可编辑配置，但随配置备份原样保存与恢复，确保导入后 Hook 侧状态与规则一致。
 * 校验时按派生键类型放宽通用字符串 / 列表长度上限（规则载荷与排除列表可能大于普通配置值）。
 */
internal object DerivedPrefKeys {

    const val RULE_PAYLOAD_COUNT = "rule_payload_count"
    const val RULE_EXCLUDED_PACKAGES = "rule_excluded_packages"
    const val GESTURE_VISIBILITY_RULES = HookKeys.GESTURE_VISIBILITY_RULES
    const val SCOPE_REQUESTED_PACKAGES = "scope_requested_packages"

    /** `rule_payload_<包名>` 与计数字段共用前缀，计数字段需单独按整数处理。 */
    fun isRulePayload(key: String): Boolean =
        key != RULE_PAYLOAD_COUNT && key.startsWith(HookKeys.RULE_PAYLOAD_PREFIX)
}
