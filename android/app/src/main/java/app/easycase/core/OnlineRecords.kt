package app.easycase.core

import app.easycase.data.CaseRecord
import app.easycase.data.DeletedRecord

/** One record's comparison between this device and the online archive (records.json / deleted.json). */
data class OnlineRecordItem(
    val id: String,
    val status: String, // local_only | cloud_only | same | different
    val localRecord: CaseRecord? = null,
    val cloudRecord: CaseRecord? = null,
    val localUpdatedAt: String = "",
    val cloudUpdatedAt: String = "",
) {
    val hasLocal: Boolean get() = localRecord != null
    val hasCloud: Boolean get() = cloudRecord != null
    val displayName: String get() {
        val rec = localRecord ?: cloudRecord ?: return id
        val name = rec.patient.name.trim().ifEmpty { "未命名患者" }
        val template = rec.templateName.trim().ifEmpty { rec.templateId }
        val chief = rec.values["chief.complaint"]?.trim().orEmpty().take(16)
        return "$name · $template" + if (chief.isNotEmpty()) " · $chief" else ""
    }
    val statusLabel: String get() = when (status) {
        OnlineRecordsLogic.LOCAL_ONLY -> "仅本地"
        OnlineRecordsLogic.CLOUD_ONLY -> "仅云端"
        OnlineRecordsLogic.SAME -> "本地云端一致"
        else -> "本地云端不一致"
    }
    val latestUpdatedAt: String get() = maxOf(localUpdatedAt, cloudUpdatedAt)
}

data class OnlineDiff(val items: List<OnlineRecordItem> = emptyList()) {
    val localOnly: Int get() = items.count { it.status == OnlineRecordsLogic.LOCAL_ONLY }
    val cloudOnly: Int get() = items.count { it.status == OnlineRecordsLogic.CLOUD_ONLY }
    val same: Int get() = items.count { it.status == OnlineRecordsLogic.SAME }
    val different: Int get() = items.count { it.status == OnlineRecordsLogic.DIFFERENT }
    val total: Int get() = items.size
}

data class OnlineUploadResult(val records: List<CaseRecord>, val deleted: List<DeletedRecord>)
data class OnlinePullResult(val records: List<CaseRecord>, val deleted: List<DeletedRecord>)
data class OnlineDeleteResult(
    val localRecords: List<CaseRecord>,
    val localDeleted: List<DeletedRecord>,
    val remoteRecords: List<CaseRecord>,
    val remoteDeleted: List<DeletedRecord>,
)

/**
 * Pure comparison/mutation logic for 同步与备份 → 在线病历管理.
 * Compares local records with cloud records.json (applying cloud deleted.json tombstones) and supports
 * explicit upload / pull / delete (with tombstones on both sides). Mirrored by Windows `Core/OnlineRecords.cs`.
 */
object OnlineRecordsLogic {
    const val LOCAL_ONLY = "local_only"
    const val CLOUD_ONLY = "cloud_only"
    const val SAME = "same"
    const val DIFFERENT = "different"

    fun latestTombstones(list: List<DeletedRecord>): Map<String, DeletedRecord> {
        val map = linkedMapOf<String, DeletedRecord>()
        for (t in list) {
            if (t.id.isBlank()) continue
            val old = map[t.id]
            if (old == null || t.deletedAt > old.deletedAt) map[t.id] = t
        }
        return map
    }

    /** Cloud records still alive after applying cloud tombstones; tombstoned stale copies are hidden. */
    fun activeRemoteRecords(remote: List<CaseRecord>, remoteDeleted: List<DeletedRecord>): Map<String, CaseRecord> {
        val tombs = latestTombstones(remoteDeleted)
        val out = linkedMapOf<String, CaseRecord>()
        for (rec in remote) {
            if (rec.id.isBlank()) continue
            val tomb = tombs[rec.id]
            if (tomb != null && tomb.deletedAt >= rec.updatedAt) continue
            out[rec.id] = rec
        }
        return out
    }

    fun findActiveRemoteRecord(remote: List<CaseRecord>, remoteDeleted: List<DeletedRecord>, id: String): CaseRecord? =
        activeRemoteRecords(remote, remoteDeleted)[id]

    fun compare(
        local: List<CaseRecord>,
        remote: List<CaseRecord>,
        localDeleted: List<DeletedRecord> = emptyList(),
        remoteDeleted: List<DeletedRecord> = emptyList(),
    ): OnlineDiff {
        val localMap = linkedMapOf<String, CaseRecord>()
        for (rec in local) if (rec.id.isNotBlank()) localMap[rec.id] = rec
        val cloudMap = activeRemoteRecords(remote, remoteDeleted)
        val items = mutableListOf<OnlineRecordItem>()
        for (id in (localMap.keys + cloudMap.keys).distinct()) {
            val l = localMap[id]
            val c = cloudMap[id]
            val status = when {
                l != null && c == null -> LOCAL_ONLY
                l == null && c != null -> CLOUD_ONLY
                l != null && c != null -> if (l.updatedAt == c.updatedAt) SAME else DIFFERENT
                else -> continue
            }
            items.add(
                OnlineRecordItem(
                    id = id,
                    status = status,
                    localRecord = l,
                    cloudRecord = c,
                    localUpdatedAt = l?.updatedAt.orEmpty(),
                    cloudUpdatedAt = c?.updatedAt.orEmpty(),
                )
            )
        }
        return OnlineDiff(items.sortedByDescending { it.latestUpdatedAt })
    }

    /** Uploads one local record to cloud: replaces the cloud copy and clears any cloud tombstone for it. */
    fun uploadRecord(remote: List<CaseRecord>, remoteDeleted: List<DeletedRecord>, record: CaseRecord): OnlineUploadResult {
        val records = remote.filter { it.id != record.id } + record
        val deleted = remoteDeleted.filter { it.id != record.id }
        return OnlineUploadResult(records.sortedByDescending { it.updatedAt }, deleted)
    }

    /** Pulls one cloud record to local: replaces the local copy and clears any local tombstone for it. */
    fun pullRecord(local: List<CaseRecord>, localDeleted: List<DeletedRecord>, cloud: CaseRecord): OnlinePullResult {
        val records = local.filter { it.id != cloud.id } + cloud
        val deleted = localDeleted.filter { it.id != cloud.id }
        return OnlinePullResult(records.sortedByDescending { it.updatedAt }, deleted)
    }

    /** Deletes one record from local + cloud and records the same tombstone timestamp on both sides. */
    fun deleteRecord(
        local: List<CaseRecord>,
        remote: List<CaseRecord>,
        localDeleted: List<DeletedRecord>,
        remoteDeleted: List<DeletedRecord>,
        id: String,
        nowIso: String,
    ): OnlineDeleteResult {
        fun withTombstone(list: List<DeletedRecord>): List<DeletedRecord> {
            val existing = latestTombstones(list).values.associateBy { it.id }.toMutableMap()
            val old = existing[id]
            if (old == null || nowIso > old.deletedAt) existing[id] = DeletedRecord(id = id, deletedAt = nowIso)
            return existing.values.sortedByDescending { it.deletedAt }
        }
        return OnlineDeleteResult(
            localRecords = local.filter { it.id != id },
            localDeleted = withTombstone(localDeleted),
            remoteRecords = remote.filter { it.id != id },
            remoteDeleted = withTombstone(remoteDeleted),
        )
    }
}
