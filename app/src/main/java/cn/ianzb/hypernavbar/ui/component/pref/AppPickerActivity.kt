package cn.ianzb.hypernavbar.ui.component.pref

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.ui.component.AppListSearchBar
import cn.ianzb.hypernavbar.ui.component.AppSectionCard
import cn.ianzb.hypernavbar.ui.component.AppTopAppBarIconAction
import cn.ianzb.hypernavbar.ui.screen.subpage.BaseSubPageActivity
import cn.ianzb.hypernavbar.ui.util.LocalSubPageScrollBehavior
import cn.ianzb.hypernavbar.ui.util.pageScrollModifiers
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.RadioButtonLocation
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Cancel returns null. Confirming an empty selection returns an empty list. */
class AppPickerContract : ActivityResultContract<AppPickerRequest, List<String>?>() {
    override fun createIntent(context: Context, input: AppPickerRequest) =
        Intent(context, AppPickerActivity::class.java).apply {
            putStringArrayListExtra("selected", ArrayList(input.selected))
            putStringArrayListExtra("excluded", ArrayList(input.excluded))
            putStringArrayListExtra("disabled", ArrayList(input.disabled))
            putExtra("multiple", input.multiple)
            putExtra("launcherOnly", input.launcherOnly)
            putExtra("allowEmpty", input.allowEmpty)
            putExtra("qualified", input.requireQualifiedName)
        }

    override fun parseResult(resultCode: Int, intent: Intent?): List<String>? =
        if (resultCode == Activity.RESULT_OK) intent?.getStringArrayListExtra("selected") else null
}

private data class PickerApp(val pkg: String, val label: String, val info: ApplicationInfo?)

class AppPickerActivity : BaseSubPageActivity() {
    override val titleRes = R.string.app_picker_title
    private val request by lazy {
        AppPickerRequest(
            selected = intent.getStringArrayListExtra("selected").orEmpty(),
            multiple = intent.getBooleanExtra("multiple", true),
            launcherOnly = intent.getBooleanExtra("launcherOnly", false),
            excluded = intent.getStringArrayListExtra("excluded").orEmpty().toSet(),
            disabled = intent.getStringArrayListExtra("disabled").orEmpty().toSet(),

            allowEmpty = intent.getBooleanExtra("allowEmpty", true),
            requireQualifiedName = intent.getBooleanExtra("qualified", false),
        )
    }

    private var selected by mutableStateOf<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        selected = request.normalize(savedInstanceState?.getStringArrayList("selection") ?: request.selected)
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putStringArrayList("selection", ArrayList(selected))
        super.onSaveInstanceState(outState)
    }

    override val topBarActions: @Composable () -> Unit = {
        val canConfirm = (request.allowEmpty || selected.isNotEmpty()) && request.invalidPackage(selected) == null
        AppTopAppBarIconAction(onClick = {
            if (canConfirm) {
                setResult(RESULT_OK, Intent().putStringArrayListExtra("selected", ArrayList(selected)))
                finish()
            }
        }) {
            Icon(
                imageVector = MiuixIcons.Symbol.Ok.toImageVector(),
                contentDescription = stringResource(R.string.action_confirm),
                tint = if (canConfirm) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.disabledOnSecondaryVariant,
                modifier = Modifier.size(28.dp),
            )
        }
    }

    private fun loadApps(): List<PickerApp> {
        val pm = packageManager
        val apps = if (request.launcherOnly) {
            val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0))
                .mapNotNull { it.activityInfo?.applicationInfo }
        } else {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        }
        val collator = Collator.getInstance(resources.configuration.locales[0])
        return apps.distinctBy { it.packageName }.filterNot { it.packageName in request.excluded }
            .map { info ->
                val pkg = info.packageName
                val label = runCatching { info.loadLabel(pm).toString().trim() }.getOrNull()
                PickerApp(pkg, label?.takeIf { it.isNotEmpty() } ?: pkg, info)
            }.sortedWith { a, b ->
                collator.compare(a.label, b.label).takeIf { it != 0 } ?: a.pkg.compareTo(b.pkg)
            }
    }

    @Composable
    override fun SubPageContent(isBlurEnabled: Boolean, contentPadding: PaddingValues) {
        var onlySelected by rememberSaveable { mutableStateOf(false) }
        var attempt by remember { mutableIntStateOf(0) }
        var query by rememberSaveable { mutableStateOf("") }
        val scroll = LocalSubPageScrollBehavior.current
        val list = rememberLazyListState()
        val result by produceState<Result<List<PickerApp>>?>(null, attempt) {
            value = null
            value = withContext(Dispatchers.IO) { runCatching { loadApps() } }
        }
        val apps = result?.getOrNull().orEmpty()
        val installed = remember(apps) { apps.associateBy { it.pkg } }
        val invalid = remember(selected) { request.invalidPackage(selected) }
        val chosen = remember(selected) { selected.toSet() }
        val unavailable = stringResource(R.string.app_picker_missing)
        val matches = remember(apps, query) { apps.filter { matchesApp(it.label, it.pkg, query) } }
        val rows = remember(matches, chosen, installed, onlySelected, query, unavailable) {
            val missing = chosen.filterNot { it in installed }.filter { matchesApp(unavailable, it, query) }
                .map { PickerApp(it, unavailable, null) }
            missing + if (onlySelected) matches.filter { it.pkg in chosen } else matches
        }
        LaunchedEffect(query, onlySelected) { list.scrollToItem(0) }
        LazyColumn(
            state = list,
            contentPadding = contentPadding,
            modifier = Modifier.fillMaxSize().imePadding().then(
                if (scroll != null) Modifier.pageScrollModifiers(
                    showTopAppBar = true,
                    topAppBarScrollBehavior = scroll,
                    contentState = list,
                ) else Modifier,
            ),
        ) {
            item(key = "picker:search") {
                AppListSearchBar(
                    query = query,
                    onQueryChange = { query = it },
                    label = stringResource(R.string.app_picker_search),
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            item(key = "picker:selection") {
                AppSectionCard(topSpace = 12.dp) {
                    SwitchPreference(
                        title = stringResource(R.string.app_picker_only_selected),
                        summary = stringResource(R.string.app_picker_selected, chosen.size),
                        checked = onlySelected,
                        onCheckedChange = { onlySelected = it },
                    )
                }
            }
            if (invalid != null) item(key = "picker:invalid") {
                PickerMessage(stringResource(R.string.app_picker_invalid, invalid))
            }
            when {
                result == null -> item { PickerMessage(stringResource(R.string.app_picker_loading)) }
                result?.isFailure == true -> item {
                    TextButton(
                        text = stringResource(R.string.app_picker_retry),
                        modifier = Modifier.padding(horizontal = 12.dp),
                        onClick = { attempt++ },
                    )
                }
                rows.isEmpty() -> item { PickerMessage(stringResource(R.string.app_picker_empty)) }
                else -> items(rows, key = { it.pkg }) { app ->
                    AppRow(app, app.pkg in chosen) { selected = request.toggle(selected, app.pkg) }
                }
            }
        }
    }

    @Composable
    private fun PickerMessage(message: String) {
        MiuixText(
            text = message,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }

    @Composable
    private fun AppRow(app: PickerApp, checked: Boolean, toggle: () -> Unit) {
        val enabled = app.pkg !in request.disabled
        val sizePx = with(LocalDensity.current) { 40.dp.roundToPx() }
        val icon by produceState<ImageBitmap?>(null, app.info, sizePx) {
            value = withContext(Dispatchers.IO) {
                val drawable = runCatching { app.info?.loadIcon(packageManager) }.getOrNull()
                    ?: packageManager.defaultActivityIcon
                runCatching { drawable.toBitmap(sizePx, sizePx).asImageBitmap() }.getOrNull()
            }
        }
        val iconSlot: @Composable () -> Unit = {
            Box(Modifier.size(40.dp)) {
                icon?.let { Image(it, null, Modifier.fillMaxSize()) }
            }
        }
        AppSectionCard {
            if (request.multiple) {
                CheckboxPreference(
                    title = app.label,
                    summary = if (enabled) app.pkg else app.pkg + " · " + stringResource(R.string.app_picker_added),
                    startAction = iconSlot,
                    checked = checked,
                    enabled = enabled,
                    checkboxLocation = CheckboxLocation.End,
                    onCheckedChange = { toggle() },
                )
            } else {
                RadioButtonPreference(
                    title = app.label,
                    summary = if (enabled) app.pkg else app.pkg + " · " + stringResource(R.string.app_picker_added),
                    startAction = iconSlot,
                    selected = checked,
                    enabled = enabled,
                    radioButtonLocation = RadioButtonLocation.End,
                    onClick = toggle,
                )
            }
        }
    }
}
