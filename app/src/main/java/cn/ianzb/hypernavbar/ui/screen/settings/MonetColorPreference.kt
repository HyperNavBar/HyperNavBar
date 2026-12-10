package cn.ianzb.hypernavbar.ui.screen.settings

import android.content.ClipData
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import cn.ianzb.hypernavbar.R
import cn.ianzb.hypernavbar.ui.component.AppArrowPreference
import cn.ianzb.hypernavbar.ui.component.AppDialog
import cn.ianzb.hypernavbar.ui.component.AppDialogButton
import cn.ianzb.hypernavbar.ui.component.AppDialogButtonRow
import cn.ianzb.hypernavbar.ui.icons.CopyOutlineIcon
import cn.ianzb.hypernavbar.ui.theme.rememberAppThemeController
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.HsvHueSlider
import top.yukonga.miuix.kmp.basic.HsvSaturationSlider
import top.yukonga.miuix.kmp.basic.HsvValueSlider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MonetColorPreference(mode: ColorSchemeMode, color: Int?, onColorChange: (Int?) -> Unit) {
    val title = stringResource(R.string.monet_custom_color)
    val automatic = stringResource(R.string.monet_follow_system)
    val currentPrimary = MiuixTheme.colorScheme.primary
    var showPicker by rememberSaveable { mutableStateOf(false) }
    AppArrowPreference(
        title = title,
        summary = if (color == null) automatic else currentPrimary.hexRgb(),
        startAction = { ColorSwatch(currentPrimary) },
        onClick = { showPicker = true },
    )
    if (!showPicker) return

    val automaticPrimary = rememberAppThemeController(mode, null).currentColors().primary
    val hex = rememberTextFieldState(color?.let { Color(it).hexRgb() }.orEmpty())
    val input = hex.text.toString().trim()
    val seed = parseMonetHexColor(input)
    val useSystem = input.isEmpty()
    val invalid = !useSystem && seed == null
    var sliderColor by rememberSaveable { mutableStateOf(color ?: automaticPrimary.toArgb()) }
    val preview = rememberAppThemeController(mode, if (useSystem) null else seed ?: sliderColor)
        .currentColors().primary
    val initialHsv = remember { hsvOf(sliderColor) }
    var hue by rememberSaveable { mutableFloatStateOf(initialHsv[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(initialHsv[1]) }
    var brightness by rememberSaveable { mutableFloatStateOf(initialHsv[2]) }
    LaunchedEffect(seed, useSystem, automaticPrimary) {
        val target = if (useSystem) automaticPrimary.toArgb() else seed ?: return@LaunchedEffect
        if (target != sliderColor) {
            val hsv = hsvOf(target)
            hue = hsv[0]
            saturation = hsv[1]
            brightness = hsv[2]
            sliderColor = target
        }
    }
    fun updateDraft() {
        val selected = Color.hsv(hue, saturation, brightness)
        sliderColor = selected.toArgb()
        hex.setTextAndPlaceCursorAtEnd(selected.hexRgb())
    }
    AppDialog(show = true, title = title, onDismissRequest = { showPicker = false }) {
        Column(
            modifier = Modifier.fillMaxWidth().heightIn(max = 230.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassTextField(
                state = hex,
                label = stringResource(R.string.monet_hex_input),
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth(),
            )
            if (invalid) {
                Text(
                    text = stringResource(R.string.monet_hex_invalid),
                    color = MiuixTheme.colorScheme.error,
                    style = MiuixTheme.textStyles.body2,
                )
            }
            ColorPreview(
                title = stringResource(R.string.monet_seed_color),
                color = seed?.let { Color(it) },
                fallback = if (useSystem) automatic else "—",
            )
            ColorPreview(
                title = stringResource(R.string.monet_generated_primary),
                color = preview.takeUnless { invalid },
                fallback = "—",
            )
            Text(stringResource(R.string.monet_color_hue), style = MiuixTheme.textStyles.body2)
            HsvHueSlider(hue, { hue = it * 360f; updateDraft() })
            Text(stringResource(R.string.monet_color_saturation), style = MiuixTheme.textStyles.body2)
            HsvSaturationSlider(hue, saturation, { saturation = it; updateDraft() })
            Text(stringResource(R.string.monet_color_brightness), style = MiuixTheme.textStyles.body2)
            HsvValueSlider(hue, saturation, brightness, { brightness = it; updateDraft() })
        }
        AppDialogButtonRow {
            AppDialogButton(
                text = stringResource(R.string.action_cancel),
                onClick = { showPicker = false },
                modifier = Modifier.weight(1f),
            )
            AppDialogButton(
                text = automatic,
                onClick = { hex.setTextAndPlaceCursorAtEnd("") },
                modifier = Modifier.weight(1f),
                enabled = !useSystem,
            )
            AppDialogButton(
                text = stringResource(R.string.action_confirm),
                onClick = {
                    onColorChange(seed)
                    showPicker = false
                },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !invalid,
            )
        }
    }
}

@Composable
private fun ColorPreview(title: String, color: Color?, fallback: String) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val code = color?.hexRgb()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
        if (color != null) ColorSwatch(color)
        Text(code ?: fallback, style = MiuixTheme.textStyles.body2)
        if (code != null) {
            IconButton(onClick = {
                scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(title, code))) }
            }) {
                Icon(
                    imageVector = CopyOutlineIcon,
                    contentDescription = stringResource(R.string.monet_copy_color, title),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ColorSwatch(color: Color) {
    Box(
        Modifier.size(16.dp)
            .background(color, CircleShape)
            .border(1.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape),
    )
}

private fun Color.hexRgb(): String = "#" + (toArgb() and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

internal fun parseMonetHexColor(input: String): Int? {
    val rgb = input.trim().removePrefix("#")
    if (rgb.length != 6 || rgb.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return null
    return rgb.toInt(16) or 0xFF000000.toInt()
}

private fun hsvOf(color: Int): FloatArray = FloatArray(3).also { AndroidColor.colorToHSV(color, it) }
