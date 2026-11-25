package page.kelp.core.storage

import app.cash.sqldelight.db.SqlDriver
import page.kelp.core.platform.getFileSizeBytes

expect fun createKelpSqlDriver(dbName: String = "kelp_v2.db", inMemory: Boolean = false): SqlDriver

expect fun getKelpDatabaseFilePath(dbName: String = "kelp_v2.db"): String?

fun getKelpDatabaseDiskUsageBytes(dbName: String = "kelp_v2.db"): Long {
    val base = getKelpDatabaseFilePath(dbName) ?: return 0L
    return getFileSizeBytes(base) +
        getFileSizeBytes("$base-wal") +
        getFileSizeBytes("$base-shm") +
        getFileSizeBytes("$base-journal")
}
