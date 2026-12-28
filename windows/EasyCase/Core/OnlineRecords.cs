namespace EasyCase.Core;

/// <summary>One record's comparison between this device and the online archive (records.json / deleted.json).</summary>
public sealed class OnlineRecordItem
{
    public string Id { get; set; } = "";
    public string Status { get; set; } = ""; // local_only | cloud_only | same | different
    public CaseRecord? LocalRecord { get; set; }
    public CaseRecord? CloudRecord { get; set; }
    public string LocalUpdatedAt { get; set; } = "";
    public string CloudUpdatedAt { get; set; } = "";
    public bool HasLocal => LocalRecord is not null;
    public bool HasCloud => CloudRecord is not null;
    public string DisplayName
    {
        get
        {
            var rec = LocalRecord ?? CloudRecord;
            if (rec is null) return Id;
            var name = (rec.Patient?.Name ?? "").Trim();
            if (name.Length == 0) name = "未命名患者";
            var template = (rec.TemplateName ?? "").Trim();
            if (template.Length == 0) template = rec.TemplateId ?? "";
            rec.Values.TryGetValue("chief.complaint", out var chief);
            chief = (chief ?? "").Trim();
            if (chief.Length > 16) chief = chief[..16];
            return $"{name} · {template}" + (chief.Length > 0 ? $" · {chief}" : "");
        }
    }
    public string StatusLabel => Status switch
    {
        OnlineRecordsLogic.LocalOnly => "仅本地",
        OnlineRecordsLogic.CloudOnly => "仅云端",
        OnlineRecordsLogic.Same => "本地云端一致",
        _ => "本地云端不一致",
    };
    public string LatestUpdatedAt => string.CompareOrdinal(LocalUpdatedAt, CloudUpdatedAt) >= 0 ? LocalUpdatedAt : CloudUpdatedAt;
}

public sealed class OnlineDiff
{
    public List<OnlineRecordItem> Items { get; set; } = new();
    public int LocalOnly => Items.Count(i => i.Status == OnlineRecordsLogic.LocalOnly);
    public int CloudOnly => Items.Count(i => i.Status == OnlineRecordsLogic.CloudOnly);
    public int Same => Items.Count(i => i.Status == OnlineRecordsLogic.Same);
    public int Different => Items.Count(i => i.Status == OnlineRecordsLogic.Different);
    public int Total => Items.Count;
}

public sealed class OnlineUploadResult
{
    public List<CaseRecord> Records { get; set; } = new();
    public List<DeletedRecord> Deleted { get; set; } = new();
}

public sealed class OnlinePullResult
{
    public List<CaseRecord> Records { get; set; } = new();
    public List<DeletedRecord> Deleted { get; set; } = new();
}

public sealed class OnlineDeleteResult
{
    public List<CaseRecord> LocalRecords { get; set; } = new();
    public List<DeletedRecord> LocalDeleted { get; set; } = new();
    public List<CaseRecord> RemoteRecords { get; set; } = new();
    public List<DeletedRecord> RemoteDeleted { get; set; } = new();
}

public sealed class OnlineLoadResult
{
    public List<CaseRecord> RemoteRecords { get; set; } = new();
    public List<DeletedRecord> RemoteDeleted { get; set; } = new();
    public OnlineDiff Diff { get; set; } = new();
}

public sealed class OnlineOperationResult
{
    public List<CaseRecord>? LocalRecords { get; set; }
    public List<DeletedRecord>? LocalDeleted { get; set; }
    public List<CaseRecord> RemoteRecords { get; set; } = new();
    public List<DeletedRecord> RemoteDeleted { get; set; } = new();
    public OnlineDiff Diff { get; set; } = new();
    public string Message { get; set; } = "";
}

/// <summary>
/// Pure comparison/mutation logic for 同步与备份 → 在线病历管理 (mirrors Android `OnlineRecords.kt`).
/// Compares local records with cloud records.json (applying cloud deleted.json tombstones) and supports
/// explicit upload / pull / delete (with tombstones on both sides).
/// </summary>
public static class OnlineRecordsLogic
{
    public const string LocalOnly = "local_only";
    public const string CloudOnly = "cloud_only";
    public const string Same = "same";
    public const string Different = "different";

    public static Dictionary<string, DeletedRecord> LatestTombstones(IEnumerable<DeletedRecord>? list)
    {
        var map = new Dictionary<string, DeletedRecord>(StringComparer.Ordinal);
        if (list is null) return map;
        foreach (var t in list)
        {
            if (t is null || string.IsNullOrWhiteSpace(t.Id)) continue;
            if (!map.TryGetValue(t.Id, out var old) || string.CompareOrdinal(t.DeletedAt, old.DeletedAt) > 0)
                map[t.Id] = new DeletedRecord { Id = t.Id, DeletedAt = t.DeletedAt ?? "" };
        }
        return map;
    }

    /// <summary>Cloud records still alive after applying cloud tombstones; tombstoned stale copies are hidden.</summary>
    public static Dictionary<string, CaseRecord> ActiveRemoteRecords(IReadOnlyList<CaseRecord> remote, IReadOnlyList<DeletedRecord>? remoteDeleted)
    {
        var tombs = LatestTombstones(remoteDeleted);
        var output = new Dictionary<string, CaseRecord>(StringComparer.Ordinal);
        foreach (var rec in remote)
        {
            if (rec is null || string.IsNullOrWhiteSpace(rec.Id)) continue;
            if (tombs.TryGetValue(rec.Id, out var tomb) && string.CompareOrdinal(tomb.DeletedAt, rec.UpdatedAt ?? "") >= 0) continue;
            output[rec.Id] = rec;
        }
        return output;
    }

    public static CaseRecord? FindActiveRemoteRecord(IReadOnlyList<CaseRecord> remote, IReadOnlyList<DeletedRecord>? remoteDeleted, string id) =>
        ActiveRemoteRecords(remote, remoteDeleted).TryGetValue(id, out var rec) ? rec : null;

    public static OnlineDiff Compare(
        IReadOnlyList<CaseRecord> local,
        IReadOnlyList<CaseRecord> remote,
        IReadOnlyList<DeletedRecord>? localDeleted = null,
        IReadOnlyList<DeletedRecord>? remoteDeleted = null)
    {
        var localMap = new Dictionary<string, CaseRecord>(StringComparer.Ordinal);
        foreach (var rec in local)
            if (rec is not null && !string.IsNullOrWhiteSpace(rec.Id)) localMap[rec.Id] = rec;
        var cloudMap = ActiveRemoteRecords(remote, remoteDeleted);
        var items = new List<OnlineRecordItem>();
        foreach (var id in localMap.Keys.Concat(cloudMap.Keys).Distinct())
        {
            localMap.TryGetValue(id, out var l);
            cloudMap.TryGetValue(id, out var c);
            string status;
            if (l is not null && c is null) status = LocalOnly;
            else if (l is null && c is not null) status = CloudOnly;
            else if (l is not null && c is not null) status = string.Equals(l.UpdatedAt ?? "", c.UpdatedAt ?? "", StringComparison.Ordinal) ? Same : Different;
            else continue;
            items.Add(new OnlineRecordItem
            {
                Id = id, Status = status, LocalRecord = l, CloudRecord = c,
                LocalUpdatedAt = l?.UpdatedAt ?? "", CloudUpdatedAt = c?.UpdatedAt ?? "",
            });
        }
        items.Sort((a, b) => string.CompareOrdinal(b.LatestUpdatedAt, a.LatestUpdatedAt));
        return new OnlineDiff { Items = items };
    }

    /// <summary>Uploads one local record to cloud: replaces the cloud copy and clears any cloud tombstone for it.</summary>
    public static OnlineUploadResult UploadRecord(IReadOnlyList<CaseRecord> remote, IReadOnlyList<DeletedRecord> remoteDeleted, CaseRecord record)
    {
        var records = remote.Where(r => r.Id != record.Id).Append(record).OrderByDescending(r => r.UpdatedAt ?? "", StringComparer.Ordinal).ToList();
        var deleted = remoteDeleted.Where(t => t.Id != record.Id).ToList();
        return new OnlineUploadResult { Records = records, Deleted = deleted };
    }

    /// <summary>Pulls one cloud record to local: replaces the local copy and clears any local tombstone for it.</summary>
    public static OnlinePullResult PullRecord(IReadOnlyList<CaseRecord> local, IReadOnlyList<DeletedRecord> localDeleted, CaseRecord cloud)
    {
        var records = local.Where(r => r.Id != cloud.Id).Append(cloud).OrderByDescending(r => r.UpdatedAt ?? "", StringComparer.Ordinal).ToList();
        var deleted = localDeleted.Where(t => t.Id != cloud.Id).ToList();
        return new OnlinePullResult { Records = records, Deleted = deleted };
    }

    /// <summary>Deletes one record from local + cloud and records the same tombstone timestamp on both sides.</summary>
    public static OnlineDeleteResult DeleteRecord(
        IReadOnlyList<CaseRecord> local,
        IReadOnlyList<CaseRecord> remote,
        IReadOnlyList<DeletedRecord> localDeleted,
        IReadOnlyList<DeletedRecord> remoteDeleted,
        string id,
        string nowIso)
    {
        List<DeletedRecord> WithTombstone(IReadOnlyList<DeletedRecord> list)
        {
            var map = LatestTombstones(list);
            if (!map.TryGetValue(id, out var old) || string.CompareOrdinal(nowIso, old.DeletedAt) > 0)
                map[id] = new DeletedRecord { Id = id, DeletedAt = nowIso };
            return map.Values.OrderByDescending(t => t.DeletedAt, StringComparer.Ordinal).ToList();
        }
        return new OnlineDeleteResult
        {
            LocalRecords = local.Where(r => r.Id != id).ToList(),
            LocalDeleted = WithTombstone(localDeleted),
            RemoteRecords = remote.Where(r => r.Id != id).ToList(),
            RemoteDeleted = WithTombstone(remoteDeleted),
        };
    }
}
