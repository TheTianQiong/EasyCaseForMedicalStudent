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

    /// <summary>Normalizes a user-edited physical examination template (stored under <see cref="PeOverrideId"/>).</summary>
    public static SectionDef? NormalizeExamOverride(SectionDef section)
    {
        var title = (section.Title ?? "").Trim();
        if (title.Length > 40) title = title[..40];
        if (title.Length == 0) title = "体格检查";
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
            if (!fid.StartsWith("pe.", StringComparison.Ordinal) || fid.Length > 64 || used.Contains(fid))
                fid = $"pe.custom.f{idx + 1}";
            var suffix = 1;
            while (used.Contains(fid))
            {
                suffix++;
                fid = $"pe.custom.f{idx + 1}x{suffix}";
            }
            used.Add(fid);
            var type = (f.Type ?? "").Trim().ToLowerInvariant();
            if (!AllowedTypes.Contains(type)) type = "textarea";
            var options = (f.Options ?? new List<string>()).Select(o => (o ?? "").Trim()).Where(o => o.Length > 0).Distinct().ToList();
            if ((type == "select" || type == "multi") && options.Count == 0) type = "textarea";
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
                Rows = f.Rows.HasValue ? Math.Clamp(f.Rows.Value, 1, 12) : (type == "textarea" ? 1 : null),
            });
        }
        if (fields.Count == 0) return null;
        return new SectionDef
        {
            Id = PeOverrideId,
            Title = title,
            Subtitle = Cut(section.Subtitle, 80),
            NormalPreset = true,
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
            var peOverride = (SectionDef?)null;
            var extra = new List<SectionDef>();
            if (customByTemplate.TryGetValue(tpl.Id, out var list) && list is not null)
            {
                var seen = new HashSet<string>();
                for (var i = 0; i < list.Count; i++)
                {
                    var sec = list[i];
                    if (sec is null) continue;
                    if (sec.Id == PeOverrideId)
                    {
                        var peNorm = NormalizeExamOverride(sec);
                        if (peNorm is not null) peOverride = peNorm;
                        continue;
                    }
                    if (!sec.Id.StartsWith(Prefix, StringComparison.Ordinal)) continue;
                    var fallback = sec.Id[Prefix.Length..];
                    if (fallback.Length == 0) fallback = $"m{i + 1}";
                    var norm = Normalize(sec, fallback);
                    if (norm is not null && norm.Id.StartsWith(Prefix, StringComparison.Ordinal) && seen.Add(norm.Id)) extra.Add(norm);
                }
            }
            if (extra.Count == 0 && peOverride is null) return tpl;
            var sections = tpl.Sections.ToList();
            if (peOverride is not null)
            {
                var peIndex = sections.FindIndex(s => s.Id == PeSectionId);
                if (peIndex >= 0) sections[peIndex] = new SectionDef
                {
                    Id = PeSectionId, Title = peOverride.Title, Subtitle = peOverride.Subtitle,
                    NormalPreset = true, Fields = peOverride.Fields,
                };
                else sections.Add(peOverride);
            }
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
