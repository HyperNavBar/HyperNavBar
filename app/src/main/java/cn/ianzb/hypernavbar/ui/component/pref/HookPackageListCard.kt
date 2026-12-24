package cn.ianzb.hypernavbar.ui.component.pref

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.prefs.ConfigState
import cn.ianzb.hypernavbar.prefs.OptionSpec
import cn.ianzb.hypernavbar.ui.component.AppArrowPreference

/**
 * 把逗号 / 分号 / 换行 / 空格分隔的文本解析为去重后的包名列表。
 */
fun parsePackageList(raw: String): List<String> =
    raw.split(',', '，', ';', '；', '\n', ' ', '\t')
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()

/** 选择应用后仍按包名列表保存，兼容旧配置。 */
@Composable
fun HookPackageListCard(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
) {
    val enabled = rememberDependencyEnabled(spec)
    val value = ConfigState.string(spec.key, spec.defaultString)
    val picker = rememberLauncherForActivityResult(remember { AppPickerContract() }) { result ->
        if (result != null && result != parsePackageList(value)) {
            ConfigState.set(spec.key, result.joinToString("\n"))
        }
    }
    val packages = parsePackageList(value)
    val summary = if (packages.isEmpty()) {
        stringResource(R.string.hook_text_not_set)
    } else {
        stringResource(R.string.hook_package_list_count, packages.size)
    }

    AppArrowPreference(
        title = stringResource(spec.titleRes),
        summary = summary,
        onClick = {
            if (enabled) picker.launch(
                AppPickerRequest(
                    selected = packages,
                ),
            )
        },
        enabled = enabled,
        modifier = modifier,
    )
}
