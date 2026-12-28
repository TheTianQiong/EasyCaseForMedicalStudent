package app.easycase.core

import app.easycase.data.Catalog
import app.easycase.data.FieldDef
import app.easycase.data.SectionDef

/**
 * User-defined template modules (e.g. 案例摘要 / 学习收获 / 带教点评).
 * Modules are stored per template with ids prefixed by "custom." and appended to the
 * built-in catalog when the effective catalog is rebuilt. Mirrors the Windows implementation.
 */
object CustomModules {
    const val PREFIX = "custom."
    val ALLOWED_TYPES = setOf("text", "textarea", "number", "decimal", "select", "multi")

    fun normalize(section: SectionDef, fallbackKey: String): SectionDef? {
        val title = section.title.trim().take(40)
        if (title.isEmpty()) return null
        val rawId = section.id.trim()
        val rawKey = if (rawId.startsWith(PREFIX)) rawId.removePrefix(PREFIX) else ""
        val key = (rawKey.ifEmpty { fallbackKey }).lowercase().filter { it.isLetterOrDigit() || it == '_' || it == '-' }.take(24)
        val moduleKey = key.ifEmpty { "m" }
        val id = PREFIX + moduleKey
        val used = mutableSetOf<String>()
        val fields = mutableListOf<FieldDef>()
        section.fields.forEachIndexed { idx, f ->
            val label = f.label.trim().take(40)
            if (label.isEmpty()) return@forEachIndexed
            var fid = f.id.trim()
            if (fid.isEmpty() || !fid.startsWith("$id.") || fid in used) fid = "$id.f${idx + 1}"
            var suffix = 1
            while (fid in used) {
                suffix++
                fid = "$id.f${idx + 1}x$suffix"
            }
            used.add(fid)
            var type = f.type.trim().lowercase()
            if (type !in ALLOWED_TYPES) type = "text"
            val options = f.options.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if ((type == "select" || type == "multi") && options.isEmpty()) type = "text"
            fields.add(
                f.copy(
                    id = fid,
                    label = label,
                    type = type,
                    placeholder = f.placeholder.trim().take(120),
                    hint = f.hint.trim().take(160),
                    unit = f.unit.trim().take(16),
                    options = options,
                    suggestions = emptyList(),
                    normal = null,
                    appliesTo = null,
                    warnLow = null,
                    warnHigh = null,
                    formula = "",
                    rows = f.rows?.coerceIn(1, 12),
                )
            )
        }
        if (fields.isEmpty()) return null
        return section.copy(
            id = id,
            title = title,
            subtitle = section.subtitle.trim().take(80),
            normalPreset = false,
            fields = fields,
        )
    }

    fun merge(base: Catalog, customByTemplate: Map<String, List<SectionDef>>): Catalog {
        if (customByTemplate.isEmpty()) return base
        val templates = base.templates.map { tpl ->
            val extra = customByTemplate[tpl.id].orEmpty()
                .mapIndexedNotNull { idx, sec ->
                    val fallback = sec.id.removePrefix(PREFIX).ifEmpty { "m${idx + 1}" }
                    normalize(sec, fallback)
                }
                .filter { it.id.startsWith(PREFIX) }
                .distinctBy { it.id }
            if (extra.isEmpty()) tpl else tpl.copy(sections = tpl.sections + extra)
        }
        return base.copy(templates = templates)
    }
}
