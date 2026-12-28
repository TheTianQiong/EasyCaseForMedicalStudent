namespace EasyCase.Core;

/// <summary>
/// User-defined template modules (e.g. 案例摘要 / 学习收获 / 带教点评).
/// Modules are stored per template with ids prefixed by "custom." and appended to the
/// built-in catalog when the effective catalog is rebuilt. Mirrors the Android implementation.
/// </summary>
public static class CustomModules
{
    public const string Prefix = "custom.";
    /// <summary>Stored as a pseudo-module section in the same local map: replaces the built-in 体格检查 section.</summary>
    public const string OverridePrefix = "override.";
    public const string PeOverrideId = "override.pe";
    public const string PeSectionId = "pe";
    public static readonly HashSet<string> AllowedTypes = new() { "text", "textarea", "number", "decimal", "select", "multi" };

    public static readonly HashSet<string> EditableTypes = new() { "text", "textarea", "number", "decimal", "select", "multi", "date", "computed" };

    public static string OverrideId(string sectionId) => OverridePrefix + (sectionId ?? "").Trim();

    public static string OverrideTargetId(string? storedId)
    {
        var id = (storedId ?? "").Trim();
        return id.StartsWith(OverridePrefix, StringComparison.Ordinal) ? id[OverridePrefix.Length..].Trim() : "";
    }

    /// <summary>Backward-compatible helper for the 体格检查 section (stored under <see cref="PeOverrideId"/>).</summary>
    public static SectionDef? NormalizeExamOverride(SectionDef section) => NormalizeOverride(PeSectionId, section, null);

    /// <summary>
    /// Normalizes a user-edited template section override (stored under `override.&lt;sectionId&gt;`).
    /// Keeps built-in field IDs/metadata when they still match <paramref name="original"/>, and generates safe IDs for new fields.
    /// </summary>
    public static SectionDef? NormalizeOverride(string sectionId, SectionDef section, SectionDef? original = null)
    {
        var sid = (sectionId ?? "").Trim();
        if (sid.Length == 0) sid = PeSectionId;
        var defaultTitle = (original?.Title ?? "").Trim();
        if (defaultTitle.Length == 0) defaultTitle = sid == PeSectionId ? "体格检查" : sid;
        var title = Cut(section.Title, 40);
        if (title.Length == 0) title = defaultTitle.Length > 40 ? defaultTitle[..40] : defaultTitle;
        var originalFields = (original?.Fields ?? new List<FieldDef>()).Where(f => f is not null).GroupBy(f => f.Id ?? "").ToDictionary(g => g.Key, g => g.First());
        var idPrefix = sid == PeSectionId ? "pe." : sid + ".";
        var newPrefix = sid == PeSectionId ? "pe.custom" : sid + ".custom";
        var used = new HashSet<string>();
        var fields = new List<FieldDef>();
        var sourceFields = section.Fields ?? new List<FieldDef>();
        for (var idx = 0; idx < sourceFields.Count; idx++)
        {
            var f = sourceFields[idx];
            if (f is null) continue;
            var label = (f.Label ?? "").Trim();
            if (label.Length > 40) label = label[..40];
            if (label.Length == 0) continue;
            var fid = (f.Id ?? "").Trim();
            originalFields.TryGetValue(fid, out var orig);
            var keepId = fid.Length > 0 && fid.Length <= 64 && !used.Contains(fid) &&
                         (orig is not null || fid.StartsWith(idPrefix, StringComparison.Ordinal) || (sid == PeSectionId && fid.StartsWith("pe.", StringComparison.Ordinal)));
            if (!keepId) fid = $"{newPrefix}.f{idx + 1}";
            var suffix = 1;
            while (used.Contains(fid))
            {
                suffix++;
                fid = $"{newPrefix}.f{idx + 1}x{suffix}";
            }
            used.Add(fid);
            originalFields.TryGetValue(fid, out var matchedOriginal);
            var type = (f.Type ?? "").Trim().ToLowerInvariant();
            if (!EditableTypes.Contains(type)) type = sid == PeSectionId ? "textarea" : "text";
            if (type == "computed" && (matchedOriginal is null || matchedOriginal.Type != "computed") && string.IsNullOrWhiteSpace(f.Formula))
                type = sid == PeSectionId ? "textarea" : "text";
            var options = (f.Options ?? new List<string>()).Select(o => (o ?? "").Trim()).Where(o => o.Length > 0).Distinct().ToList();
            if ((type == "select" || type == "multi") && options.Count == 0) type = sid == PeSectionId ? "textarea" : "text";
            var normal = Cut(f.Normal, 1000);
            var suggestions = (f.Suggestions ?? new List<string>()).Select(x => (x ?? "").Trim()).Where(x => x.Length > 0).Distinct().Take(30).ToList();
            fields.Add(new FieldDef
            {
                Id = fid,
                Label = label,
                Type = type,
                Required = f.Required,
                Placeholder = Cut(f.Placeholder, 120),
                Hint = Cut(f.Hint, 160),
                Unit = Cut(f.Unit, 16),
                Options = options,
                Suggestions = suggestions,
                Normal = normal.Length > 0 ? normal : null,
                AppliesTo = matchedOriginal?.AppliesTo,
                WarnLow = matchedOriginal?.WarnLow,
                WarnHigh = matchedOriginal?.WarnHigh,
                Formula = matchedOriginal is not null && matchedOriginal.Type == "computed" ? matchedOriginal.Formula : Cut(f.Formula, 120),
                Rows = f.Rows.HasValue ? Math.Clamp(f.Rows.Value, 1, 12) : (type == "textarea" ? 1 : null),
            });
        }
        if (fields.Count == 0) return null;
        return new SectionDef
        {
            Id = OverrideId(sid),
            Title = title,
            Subtitle = Cut(section.Subtitle, 80),
            NormalPreset = original?.NormalPreset ?? (sid == PeSectionId),
            Fields = fields,
        };
    }

    public static SectionDef? Normalize(SectionDef section, string fallbackKey)
    {
        var title = (section.Title ?? "").Trim();
        if (title.Length > 40) title = title[..40];
        if (title.Length == 0) return null;
        var rawId = (section.Id ?? "").Trim();
        var rawKey = rawId.StartsWith(Prefix, StringComparison.Ordinal) ? rawId[Prefix.Length..] : "";
        var keySource = rawKey.Length > 0 ? rawKey : (fallbackKey ?? "");
        var key = new string(keySource.ToLowerInvariant()
            .Where(c => char.IsLetterOrDigit(c) || c == '_' || c == '-').Take(24).ToArray());
        var moduleKey = key.Length > 0 ? key : "m";
        var id = Prefix + moduleKey;
        var used = new HashSet<string>();
        var fields = new List<FieldDef>();
        var sourceFields = section.Fields ?? new List<FieldDef>();
        for (var idx = 0; idx < sourceFields.Count; idx++)
        {
            var f = sourceFields[idx];
            if (f is null) continue;
            var label = (f.Label ?? "").Trim();
            if (label.Length > 40) label = label[..40];
            if (label.Length == 0) continue;
            var fid = (f.Id ?? "").Trim();
            if (fid.Length == 0 || !fid.StartsWith(id + ".", StringComparison.Ordinal) || used.Contains(fid)) fid = $"{id}.f{idx + 1}";
            var suffix = 1;
            while (used.Contains(fid))
            {
                suffix++;
                fid = $"{id}.f{idx + 1}x{suffix}";
            }
            used.Add(fid);
            var type = (f.Type ?? "").Trim().ToLowerInvariant();
            if (!AllowedTypes.Contains(type)) type = "text";
            var options = (f.Options ?? new List<string>()).Select(o => (o ?? "").Trim()).Where(o => o.Length > 0).Distinct().ToList();
            if ((type == "select" || type == "multi") && options.Count == 0) type = "text";
            fields.Add(new FieldDef
            {
                Id = fid,
                Label = label,
                Type = type,
                Required = f.Required,
                Placeholder = Cut(f.Placeholder, 120),
                Hint = Cut(f.Hint, 160),
                Unit = Cut(f.Unit, 16),
                Options = options,
                Rows = f.Rows.HasValue ? Math.Clamp(f.Rows.Value, 1, 12) : null,
            });
        }
        if (fields.Count == 0) return null;
        return new SectionDef
        {
            Id = id,
            Title = title,
            Subtitle = Cut(section.Subtitle, 80),
            NormalPreset = false,
            Fields = fields,
        };
    }

    private static string Cut(string? s, int max)
    {
        var v = (s ?? "").Trim();
        return v.Length > max ? v[..max] : v;
    }

    public static Catalog Merge(Catalog baseCatalog, Dictionary<string, List<SectionDef>> customByTemplate)
    {
        if (customByTemplate is null || customByTemplate.Count == 0) return baseCatalog;
        var templates = baseCatalog.Templates.Select(tpl =>
        {
            var overrides = new Dictionary<string, SectionDef>();
            var extra = new List<SectionDef>();
            if (customByTemplate.TryGetValue(tpl.Id, out var list) && list is not null)
            {
                var seen = new HashSet<string>();
                for (var i = 0; i < list.Count; i++)
                {
                    var sec = list[i];
                    if (sec is null) continue;
                    if (sec.Id.StartsWith(OverridePrefix, StringComparison.Ordinal))
                    {
                        var targetId = OverrideTargetId(sec.Id);
                        if (targetId.Length == 0) continue;
                        var original = tpl.Sections.FirstOrDefault(s => s.Id == targetId);
                        var overrideNorm = NormalizeOverride(targetId, sec, original);
                        if (overrideNorm is not null) overrides[targetId] = new SectionDef
                        {
                            Id = targetId, Title = overrideNorm.Title, Subtitle = overrideNorm.Subtitle,
                            NormalPreset = overrideNorm.NormalPreset, Fields = overrideNorm.Fields,
                        };
                        continue;
                    }
                    if (!sec.Id.StartsWith(Prefix, StringComparison.Ordinal)) continue;
                    var fallback = sec.Id[Prefix.Length..];
                    if (fallback.Length == 0) fallback = $"m{i + 1}";
                    var norm = Normalize(sec, fallback);
                    if (norm is not null && norm.Id.StartsWith(Prefix, StringComparison.Ordinal) && seen.Add(norm.Id)) extra.Add(norm);
                }
            }
            if (extra.Count == 0 && overrides.Count == 0) return tpl;
            var existingIds = tpl.Sections.Select(s => s.Id).ToHashSet();
            var sections = tpl.Sections.Select(s => overrides.TryGetValue(s.Id, out var replaced) ? replaced : s).ToList();
            sections.AddRange(overrides.Where(kv => !existingIds.Contains(kv.Key)).Select(kv => kv.Value));
            sections.AddRange(extra);
            return new Template
            {
                Id = tpl.Id, Name = tpl.Name, ShortName = tpl.ShortName, Icon = tpl.Icon, Accent = tpl.Accent,
                Department = tpl.Department, SuitableFor = tpl.SuitableFor, Description = tpl.Description,
                DefaultGender = tpl.DefaultGender,
                AiFocus = tpl.AiFocus, ChiefSuggestions = tpl.ChiefSuggestions, HpiSuggestions = tpl.HpiSuggestions,
                Checklist = tpl.Checklist, RedFlags = tpl.RedFlags, Differentials = tpl.Differentials,
                Sections = sections,
            };
        }).ToList();
        return new Catalog
        {
            SchemaVersion = baseCatalog.SchemaVersion,
            App = baseCatalog.App,
            UpdatedAt = baseCatalog.UpdatedAt,
            PatientFields = baseCatalog.PatientFields,
            HpiGuide = baseCatalog.HpiGuide,
            AiPresets = baseCatalog.AiPresets,
            Templates = templates,
        };
    }

}
