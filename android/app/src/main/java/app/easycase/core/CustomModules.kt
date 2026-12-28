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
    /** Stored as a pseudo-module section in the same local map: replaces the built-in 体格检查 section. */
    const val OVERRIDE_PREFIX = "override."
    const val PE_OVERRIDE_ID = "override.pe"
    const val PE_SECTION_ID = "pe"
    val ALLOWED_TYPES = setOf("text", "textarea", "number", "decimal", "select", "multi")

    /** Normalizes a user-edited physical examination template (stored under [PE_OVERRIDE_ID]). */
    fun normalizeExamOverride(section: SectionDef): SectionDef? {
        val title = section.title.trim().take(40).ifEmpty { "体格检查" }
        val used = mutableSetOf<String>()
        val fields = mutableListOf<FieldDef>()
        section.fields.forEachIndexed { idx, f ->
            val label = f.label.trim().take(40)
            if (label.isEmpty()) return@forEachIndexed
            var fid = f.id.trim()
            if (!fid.startsWith("pe.") || fid.length > 64 || fid in used) {
                fid = "pe.custom.f${idx + 1}"
            }
            var suffix = 1
            while (fid in used) {
                suffix++
                fid = "pe.custom.f${idx + 1}x$suffix"
            }
            used.add(fid)
            var type = f.type.trim().lowercase()
            if (type !in ALLOWED_TYPES) type = "textarea"
            val options = f.options.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if ((type == "select" || type == "multi") && options.isEmpty()) type = "textarea"
            val normal = f.normal?.trim()?.take(1000)?.ifEmpty { null }
            val suggestions = f.suggestions.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(30)
            fields.add(
                f.copy(
                    id = fid,
                    label = label,
                    type = type,
                    placeholder = f.placeholder.trim().take(120),
                    hint = f.hint.trim().take(160),
                    unit = f.unit.trim().take(16),
                    options = options,
                    suggestions = suggestions,
                    normal = normal,
                    appliesTo = null,
                    warnLow = null,
                    warnHigh = null,
                    formula = "",
                    rows = f.rows?.coerceIn(1, 12) ?: if (type == "textarea") 1 else null,
                )
            )
        }
        if (fields.isEmpty()) return null
        return section.copy(
            id = PE_OVERRIDE_ID,
            title = title,
            subtitle = section.subtitle.trim().take(80),
            normalPreset = true,
            fields = fields,
        )
    }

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
            val raw = customByTemplate[tpl.id].orEmpty()
            val peOverride = raw.firstOrNull { it.id == PE_OVERRIDE_ID }?.let {
                normalizeExamOverride(it)?.copy(id = PE_SECTION_ID)
            }
            val extra = raw
                .filter { it.id.startsWith(PREFIX) }
                .mapIndexedNotNull { idx, sec ->
                    val fallback = sec.id.removePrefix(PREFIX).ifEmpty { "m${idx + 1}" }
                    normalize(sec, fallback)
                }
                .filter { it.id.startsWith(PREFIX) }
                .distinctBy { it.id }
            if (extra.isEmpty() && peOverride == null) return@map tpl
            var sections = tpl.sections
            if (peOverride != null) {
                sections = if (sections.any { it.id == PE_SECTION_ID }) {
                    sections.map { if (it.id == PE_SECTION_ID) peOverride else it }
                } else sections + peOverride
            }
            if (extra.isNotEmpty()) sections = sections + extra
            tpl.copy(sections = sections)
        }
        return base.copy(templates = templates)
    }
}
