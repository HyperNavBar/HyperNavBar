package cn.ianzb.hypernavbar.ui.component.search

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.ianzb.hypernavbar.ui.component.appPageHorizontalInsets
import cn.ianzb.hypernavbar.ui.component.appTopBarSafeInsets
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Search

@Composable
fun AppSearchOverlay(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    blurEnabled: Boolean = true,
    scrollOffset: () -> Float = { 0f },
    searchTopPadding: () -> Dp = { 0.dp },
    content: @Composable ColumnScope.(String) -> Unit,
) {
    GlassSearchOverlay(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        label = label,
        scrollMaterialThreshold = 0.dp,
        modifier = modifier,
        blurEnabled = blurEnabled,
        searchIcon = MiuixIcons.Symbol.Search.toImageVector(),
        closeIcon = MiuixIcons.Symbol.Close1.toImageVector(),
        scrollOffset = scrollOffset,
        searchTopPadding = searchTopPadding,
        topInsets = appTopBarSafeInsets(),
        horizontalInsetsModifier = Modifier.appPageHorizontalInsets(),
        content = content,
    )
}
