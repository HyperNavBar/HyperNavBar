package cn.ianzb.hypernavbar.ui.component

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.UpdateChecker
import cn.ianzb.hypernavbar.ui.util.LocalPreferenceBackdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.symbol.toImageVector

@Composable
fun UpdateDialog(
    info: UpdateChecker.UpdateInfo,
    onDismissRequest: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var apkPath by rememberSaveable(info.latestVersion) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    val install = {
        val file = apkPath?.let(::File)
        if (file?.isFile != true) {
            apkPath = null
            error = R.string.update_download_failed
        } else {
            runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
                )
                onDismissRequest()
            }.onFailure { error = R.string.update_install_failed }
        }
        Unit
    }
    val installPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) install()
        else error = R.string.update_install_permission
    }
    val requestInstall = {
        if (context.packageManager.canRequestPackageInstalls()) {
            install()
        } else {
            runCatching {
                installPermission.launch(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()),
                )
            }.onFailure { error = R.string.update_install_failed }
        }
        Unit
    }
    AppDialog(
        show = true,
        title = stringResource(R.string.update_available_title),
        summary = stringResource(
            R.string.update_available_summary,
            info.currentVersion,
            info.latestVersion,
        ),
        onDismissRequest = { if (!downloading) onDismissRequest() },
    ) {
        if (info.releaseNotes.isNotBlank()) {
            UpdateMarkdown(info.releaseNotes)
        }
        if (downloading || apkPath != null) {
            val percent = if (apkPath != null) 100 else progress
            BasicText(
                text = if (percent != null) stringResource(R.string.update_download_progress, percent)
                else stringResource(R.string.update_downloading),
                style = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurface),
            )
            LinearProgressIndicator(
                progress = percent?.div(100f),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
        }
        (error ?: R.string.update_apk_unavailable.takeIf { info.apk == null })?.let {
            BasicText(
                text = stringResource(it),
                style = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.error),
            )
        }
        AppDialogButtonRow {
            AppDialogButton(
                text = stringResource(R.string.update_later),
                onClick = onDismissRequest,
                modifier = Modifier.weight(1f),
                enabled = !downloading,
            )
            AppDialogButton(
                text = stringResource(if (apkPath != null) R.string.update_install else R.string.update_now),
                onClick = {
                    error = null
                    val asset = info.apk
                    if (apkPath != null) {
                        requestInstall()
                    } else if (!downloading && asset != null) {
                        downloading = true
                        progress = null
                        scope.launch {
                            try {
                                apkPath = UpdateChecker.downloadApk(context, asset) { percent ->
                                    withContext(Dispatchers.Main) { progress = percent }
                                }.path
                                requestInstall()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = R.string.update_download_failed
                            } finally {
                                downloading = false
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !downloading && info.apk != null,
            )
        }
    }
}

@Composable
internal fun CurrentChangelogSheet(show: Boolean, version: String, notes: String, onDismissRequest: () -> Unit) {
    val backdrop = LocalPreferenceBackdrop.current
    val scrollState = rememberScrollState()
    LaunchedEffect(show) {
        if (show) scrollState.scrollTo(0)
    }
    val summaryStyle = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    GlassBottomSheet(
        modifier = Modifier.windowInsetsPadding(AppPageContentWindowInsets),
        show = show,
        backdrop = backdrop,
        progressiveBlur = backdrop != null,
        title = stringResource(R.string.current_changelog),
        onDismissRequest = onDismissRequest,
        scrollOffset = { scrollState.value.toFloat() },
        headerBottomContent = {
            BasicText(
                text = stringResource(R.string.check_update_summary, version),
                style = summaryStyle,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        },
        endAction = {
            GlassIconButton(onClick = onDismissRequest) {
                Icon(
                    imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                    contentDescription = stringResource(R.string.action_cancel),
                    modifier = Modifier.size(28.dp),
                )
            }
        },
    ) { headerPadding ->
        Column(
            modifier = Modifier.fillMaxWidth()
                .heightIn(max = 440.dp)
                .verticalScroll(scrollState)
                .padding(headerPadding)
                .padding(horizontal = 12.dp, vertical = 12.dp),
        ) {
            if (notes.isBlank()) {
                BasicText(text = stringResource(R.string.current_changelog_unavailable), style = summaryStyle)
            } else {
                UpdateMarkdown(notes, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private val markdownParser = Parser.builder().build()
private val markdownRenderer = HtmlRenderer.builder().escapeHtml(true).sanitizeUrls(true).build()

@Composable
private fun UpdateMarkdown(
    markdown: String,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .heightIn(max = 240.dp)
        .verticalScroll(rememberScrollState())
        .padding(bottom = 12.dp),
) {
    val linkColor = MiuixTheme.colorScheme.primary
    val text = remember(markdown, linkColor) {
        val html = markdownRenderer.render(markdownParser.parse(markdown))
            .replace("<code>", "<tt>")
            .replace("</code>", "</tt>")
        AnnotatedString.fromHtml(
            html,
            linkStyles = TextLinkStyles(
                style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
            ),
        )
    }
    BasicText(
        text = text,
        style = MiuixTheme.textStyles.body2.copy(color = MiuixTheme.colorScheme.onSurfaceVariantSummary),
        modifier = modifier,
    )
}
