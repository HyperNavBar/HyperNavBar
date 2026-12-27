package cn.ianzb.hypernavbar.rules

import cn.ianzb.hypernavbar.hook.prefs.HookKeys
import cn.ianzb.hypernavbar.prefs.DerivedPrefKeys
import cn.ianzb.hypernavbar.prefs.PrefsStore
import org.json.JSONObject

/**
 * 把合并后的模块规则发布到跨进程配置（RemotePreferences），供 hook 进程读取。
 *
 * 每个包名一个载荷键（官方字段格式的 activityRules JSON），避免单个配置值过大。
 */
object HookRulePublisher {

    /** 发布模块规则，返回发布的包名列表（不含被排除的应用）。 */
    fun publish(merged: JSONObject): List<String> {
        val payloads = RuleConverter.buildHookPayloads(merged)
        val excluded = RuleConverter.excludedPackages(merged)

        // 清理已不存在于最新规则中的包（含旧版遗留载荷）。
        // 注意：不能调用 PrefsStore.remove —— LSPosed 远程偏好能实时同步「写入」，
        // 但删除键不会同步到 hook 进程（system_server），会残留旧载荷直到系统重启。
        // 这里改写为空串（一次 PUT），hook 侧按「空载荷」跳过注入。
        val prefix = HookKeys.RULE_PAYLOAD_PREFIX
        PrefsStore.getAll().keys
            .filter(DerivedPrefKeys::isRulePayload)
            .forEach { storageKey ->
                val pkg = storageKey.removePrefix(prefix)
                if (!payloads.containsKey(pkg)) PrefsStore.put(storageKey, "")
            }

        payloads.forEach { (pkg, json) -> PrefsStore.put(HookKeys.payloadKey(pkg), json) }
        PrefsStore.put(DerivedPrefKeys.RULE_PAYLOAD_COUNT, payloads.size)
        PrefsStore.put(DerivedPrefKeys.RULE_EXCLUDED_PACKAGES, excluded)
        // 应用级小白条状态规则（供 SystemUI 侧「手势提示线」Hook 读取；无规则时写空串）
        PrefsStore.put(HookKeys.GESTURE_VISIBILITY_RULES, encodeVisibilityRules(merged))
        return payloads.keys.toList()
    }

    /** 清空全部模块规则载荷。 */
    fun clear() {
        PrefsStore.getAll().keys
            .filter(DerivedPrefKeys::isRulePayload)
            .forEach { PrefsStore.put(it, "") }
        PrefsStore.put(DerivedPrefKeys.RULE_PAYLOAD_COUNT, 0)
        PrefsStore.put(DerivedPrefKeys.RULE_EXCLUDED_PACKAGES, emptySet<String>())
        PrefsStore.put(HookKeys.GESTURE_VISIBILITY_RULES, "")
    }

    private fun encodeVisibilityRules(merged: JSONObject): String {
        val visibility = RuleConverter.buildVisibilityRules(merged)
        if (visibility.isEmpty()) return ""
        val json = JSONObject()
        visibility.forEach { (pkg, value) -> json.put(pkg, value) }
        return json.toString()
    }

    fun count(): Int = PrefsStore.getInt(DerivedPrefKeys.RULE_PAYLOAD_COUNT, 0)

    /** 当前被规则标记为排除 Hook 的应用集合。 */
    fun excludedPackages(): Set<String> = PrefsStore.getStringSet(DerivedPrefKeys.RULE_EXCLUDED_PACKAGES, emptySet())

    /** 当前已发布规则的包名列表（忽略被清空的载荷）。 */
    fun ruledPackages(): List<String> =
        PrefsStore.getAll().entries
            .filter {
                DerivedPrefKeys.isRulePayload(it.key) &&
                    (it.value as? String)?.isNotBlank() == true
            }
            .map { it.key.removePrefix(HookKeys.RULE_PAYLOAD_PREFIX) }
}
