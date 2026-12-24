package cn.ianzb.hypernavbar.ui.component.pref

/** Multi-select by default. Disabled entries remain visible, excluded entries are omitted. */
data class AppPickerRequest(
    val selected: List<String> = emptyList(),
    val multiple: Boolean = true,
    val launcherOnly: Boolean = false,
    val excluded: Set<String> = emptySet(),
    val disabled: Set<String> = emptySet(),
    val allowEmpty: Boolean = true,
    val requireQualifiedName: Boolean = false,
)

internal fun AppPickerRequest.normalize(names: List<String>): List<String> {
    val valid = names.asSequence().filter { it.isNotBlank() && it !in excluded && it !in disabled }.distinct()
    return (if (multiple) valid else valid.take(1)).toList()
}

internal fun AppPickerRequest.toggle(current: List<String>, pkg: String): List<String> = when {
    pkg in disabled || pkg in excluded -> current
    pkg in current -> current - pkg
    multiple -> current + pkg
    else -> listOf(pkg)
}

internal fun matchesApp(label: String, pkg: String, query: String): Boolean =
    label.contains(query.trim(), ignoreCase = true) || pkg.contains(query.trim(), ignoreCase = true)

private val qualifiedPackage = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

internal fun AppPickerRequest.invalidPackage(names: List<String>): String? =
    if (requireQualifiedName) names.firstOrNull { !qualifiedPackage.matches(it) } else null
