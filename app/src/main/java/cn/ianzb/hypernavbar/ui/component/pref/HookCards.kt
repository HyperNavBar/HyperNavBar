package cn.ianzb.hypernavbar.ui.component.pref

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.hook.rule.SystemVersion
import cn.ianzb.hypernavbar.prefs.ConfigState
import cn.ianzb.hypernavbar.prefs.OptionSpec
import cn.ianzb.hypernavbar.prefs.OsRequirement
import cn.ianzb.hypernavbar.ui.component.AppArrowPreference
import cn.ianzb.hypernavbar.xposed.HookStatus
import cn.ianzb.hypernavbar.xposed.HookStatusReader
import cn.ianzb.hypernavbar.xposed.XposedServiceManager
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/** 副标题：基础文案。 */
@Composable
private fun optionSummary(spec: OptionSpec): String? =
    spec.summaryRes.takeIf { it != 0 }?.let { stringResource(it) }

/**
 * 大标题 +（可选）状态标签。
 *
 * 标题字号 / 字重与 Miuix `BasicComponent` 默认标题一致；标签紧跟在标题文字后，
 * 标题过长时由标签保持自身宽度、标题自行换行。
 */
@Composable
private fun HookTitleWithStatus(
    title: String,
    status: HookStatus?,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MiuixText(
            text = title,
            modifier = Modifier.weight(1f, fill = false),
            fontSize = MiuixTheme.textStyles.headline1.fontSize,
            fontWeight = FontWeight.Medium,
            color = if (enabled) {
                MiuixTheme.colorScheme.onBackground
            } else {
                MiuixTheme.colorScheme.disabledOnSecondaryVariant
            },
        )
        if (status != null) {
            Spacer(Modifier.width(8.dp))
            HookStatusBadge(status)
        }
    }
}

@Composable
private fun HookSummary(text: String?, enabled: Boolean) {
    if (text == null) return
    MiuixText(
        text = text,
        modifier = Modifier.padding(top = 2.dp),
        fontSize = MiuixTheme.textStyles.body2.fontSize,
        color = if (enabled) {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        } else {
            MiuixTheme.colorScheme.disabledOnSecondaryVariant
        },
    )
}

private fun hookStatus(spec: OptionSpec, enabled: Boolean, checked: Boolean): HookStatus? {
    val unsupported = spec.osRequirement != OsRequirement.NONE &&
        !spec.osRequirement.satisfiedBy(SystemVersion.current())
    return when {
        unsupported -> HookStatus.UNAVAILABLE
        !enabled || !checked || !XposedServiceManager.isActivated -> null
        else -> when (HookStatusReader.statusOf(spec.statusId)) {
            true -> HookStatus.APPLIED
            false -> HookStatus.NOT_APPLIED
            null -> null
        }
    }
}

/** 带 switch 的卡片：关时不 hook，开时 hook。 */
@Composable
fun HookSwitchCard(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
) {
    val enabled = rememberDependencyEnabled(spec)
    val checked = ConfigState.bool(spec.key, spec.defaultBoolean)
    val status = hookStatus(spec, enabled, checked)
    BasicComponent(
        modifier = modifier,
        enabled = enabled,
        onClick = { ConfigState.set(spec.key, !checked) },
        endActions = {
            Switch(
                checked = checked,
                onCheckedChange = { ConfigState.set(spec.key, it) },
                enabled = enabled,
            )
        },
    ) {
        HookTitleWithStatus(
            title = stringResource(spec.titleRes),
            status = status,
            enabled = enabled,
        )
        HookSummary(text = optionSummary(spec), enabled = enabled)
    }
}

/** 带 checkbox 的卡片。 */
@Composable
fun HookCheckboxCard(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
) {
    val enabled = rememberDependencyEnabled(spec)
    val checked = ConfigState.bool(spec.key, spec.defaultBoolean)
    val status = hookStatus(spec, enabled, checked)
    BasicComponent(
        modifier = modifier,
        enabled = enabled,
        onClick = { ConfigState.set(spec.key, !checked) },
        endActions = {
            Checkbox(
                state = ToggleableState(checked),
                onClick = { ConfigState.set(spec.key, !checked) },
                enabled = enabled,
            )
        },
    ) {
        HookTitleWithStatus(
            title = stringResource(spec.titleRes),
            status = status,
            enabled = enabled,
        )
        HookSummary(text = optionSummary(spec), enabled = enabled)
    }
}

/** 带 arrow 的卡片：点击进入下级页面。 */
@Composable
fun HookArrowCard(
    spec: OptionSpec,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val enabled = rememberDependencyEnabled(spec)
    AppArrowPreference(
        title = stringResource(spec.titleRes),
        summary = spec.summaryRes.takeIf { it != 0 }?.let { stringResource(it) },
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
    )
}