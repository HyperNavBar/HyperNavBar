package cn.ianzb.hypernavbar.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import cn.ianzb.hypernavbar.R
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.SearchBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Inline list search. The caller renders the filtered rows in its existing lazy list. */
@Composable
internal fun AppListSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    inset: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun expand(value: Boolean) {
        expanded = value
        if (!value) {
            focus.clearFocus()
            onQueryChange("")
        }
    }
    SearchBar(
        modifier = modifier,
        insideMargin = DpSize(if (inset) 12.dp else 0.dp, 0.dp),
        expanded = expanded,
        onExpandedChange = ::expand,
        inputField = {
            InputField(
                query = query,
                onQueryChange = onQueryChange,
                onSearch = { focus.clearFocus() },
                expanded = expanded,
                onExpandedChange = ::expand,
                label = label,
            )
        },
        outsideEndAction = {
            Text(
                text = stringResource(R.string.action_cancel),
                modifier = Modifier.padding(end = if (inset) 12.dp else 0.dp)
                    .clickable { expand(false) }.padding(vertical = 10.dp),
                style = MiuixTheme.textStyles.main,
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.primary,
            )
        },
    ) {}
}
