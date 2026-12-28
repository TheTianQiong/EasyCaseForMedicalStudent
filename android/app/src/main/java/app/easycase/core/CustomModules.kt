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

    val EDITABLE_TYPES = setOf("text", "textarea", "number", "decimal", "select", "multi", "date", "computed")

    fun overrideId(sectionId: String): String = OVERRIDE_PREFIX + sectionId.trim()

    fun overrideTargetId(storedId: String): String =
        if (storedId.startsWith(OVERRIDE_PREFIX)) storedId.removePrefix(OVERRIDE_PREFIX).trim() else ""

    /** Backward-compatible helper for the 体格检查 section (stored under [PE_OVERRIDE_ID]). */
    fun normalizeExamOverride(section: SectionDef): SectionDef? = normalizeOverride(PE_SECTION_ID, section, null)

    /**
     * Normalizes a user-edited template section override (stored under `override.<sectionId>`).
     * Keeps built-in field IDs/metadata when they still match [original], and generates safe IDs for new fields.
     */
    fun normalizeOverride(sectionId: String, section: SectionDef, original: SectionDef? = null): SectionDef? {
        val sid = sectionId.trim().ifEmpty { PE_SECTION_ID }
        val defaultTitle = original?.title?.trim().orEmpty().ifEmpty { if (sid == PE_SECTION_ID) "体格检查" else sid }
        val title = section.title.trim().take(40).ifEmpty { defaultTitle.take(40) }
        val origFields = original?.fields?.associateBy { it.id }.orEmpty()
        val idPrefix = if (sid == PE_SECTION_ID) "pe." else "$sid."
        val newPrefix = if (sid == PE_SECTION_ID) "pe.custom" else "$sid.custom"
        val used = mutableSetOf<String>()
        val fields = mutableListOf<FieldDef>()
        section.fields.forEachIndexed { idx, f ->
            val label = f.label.trim().take(40)
            if (label.isEmpty()) return@forEachIndexed
            var fid = f.id.trim()
            val orig = origFields[fid]
            val keepId = fid.isNotEmpty() && fid.length <= 64 && fid !in used &&
                (orig != null || fid.startsWith(idPrefix) || (sid == PE_SECTION_ID && fid.startsWith("pe.")))
            if (!keepId) fid = "$newPrefix.f${idx + 1}"
            var suffix = 1
            while (fid in used) {
                suffix++
                fid = "$newPrefix.f${idx + 1}x$suffix"
            }
            used.add(fid)
            val matchedOriginal = origFields[fid]
            var type = f.type.trim().lowercase()
            if (type !in EDITABLE_TYPES) type = if (sid == PE_SECTION_ID) "textarea" else "text"
            if (type == "computed" && (matchedOriginal == null || matchedOriginal.type != "computed") && f.formula.isBlank()) {
                type = if (sid == PE_SECTION_ID) "textarea" else "text"
            }
            val options = f.options.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if ((type == "select" || type == "multi") && options.isEmpty()) {
                type = if (sid == PE_SECTION_ID) "textarea" else "text"
            }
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
                    appliesTo = if (matchedOriginal != null) matchedOriginal.appliesTo else null,
                    warnLow = if (matchedOriginal != null) matchedOriginal.warnLow else null,
                    warnHigh = if (matchedOriginal != null) matchedOriginal.warnHigh else null,
                    formula = if (matchedOriginal != null && matchedOriginal.type == "computed") matchedOriginal.formula else f.formula.trim(),
                    rows = f.rows?.coerceIn(1, 12) ?: if (type == "textarea") 1 else null,
                )
            )
        }
        if (fields.isEmpty()) return null
        return section.copy(
            id = overrideId(sid),
            title = title,
            subtitle = section.subtitle.trim().take(80),
            normalPreset = original?.normalPreset ?: (sid == PE_SECTION_ID),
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
            val overrides = linkedMapOf<String, SectionDef>()
            for (sec in raw) {
                if (!sec.id.startsWith(OVERRIDE_PREFIX)) continue
                val targetId = overrideTargetId(sec.id)
                if (targetId.isEmpty()) continue
                val original = tpl.sections.firstOrNull { it.id == targetId }
                val norm = normalizeOverride(targetId, sec, original) ?: continue
                overrides[targetId] = norm.copy(id = targetId)
            }
            val extra = raw
                .filter { it.id.startsWith(PREFIX) }
                .mapIndexedNotNull { idx, sec ->
                    val fallback = sec.id.removePrefix(PREFIX).ifEmpty { "m${idx + 1}" }
                    normalize(sec, fallback)
                }
                .filter { it.id.startsWith(PREFIX) }
                .distinctBy { it.id }
            if (extra.isEmpty() && overrides.isEmpty()) return@map tpl
            var sections = tpl.sections
            if (overrides.isNotEmpty()) {
                val existingIds = sections.map { it.id }.toSet()
                sections = sections.map { overrides[it.id] ?: it } + overrides.filterKeys { it !in existingIds }.values
            }
            if (extra.isNotEmpty()) sections = sections + extra
            tpl.copy(sections = sections)
        }
        return base.copy(templates = templates)
    }

}
