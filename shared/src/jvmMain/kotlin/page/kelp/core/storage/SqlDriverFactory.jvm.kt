package page.kelp.core.storage

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import page.kelp.core.platform.getAppDataDirectoryPath
import java.io.File

actual fun createKelpSqlDriver(dbName: String, inMemory: Boolean): SqlDriver {
    val url = if (inMemory) {
        JdbcSqliteDriver.IN_MEMORY
    } else {
        val dbFile = File(getAppDataDirectoryPath(), dbName)
        dbFile.parentFile?.mkdirs()
        "jdbc:sqlite:${dbFile.absolutePath}"
    }
    val driver = JdbcSqliteDriver(url)
    val currentVersion = runCatching {
        driver.executeQuery(
            identifier = null,
            sql = "PRAGMA user_version;",
            mapper = { cursor ->
                val v = if (cursor.next().value) (cursor.getLong(0) ?: 0L) else 0L
                QueryResult.Value(v)
            },
            parameters = 0
        ).value
    }.getOrDefault(0L)

    when {
        currentVersion <= 0L -> {
            KelpDatabaseSchema.create(driver)
            KelpDatabaseSchema.ensureUserProfilesV5Columns(driver)
        }
        currentVersion < KelpDatabaseSchema.version -> {
            KelpDatabaseSchema.migrate(driver, currentVersion, KelpDatabaseSchema.version)
        }
    }
    if (currentVersion < KelpDatabaseSchema.version) {
        runCatching {
            driver.execute(null, "PRAGMA user_version = ${KelpDatabaseSchema.version};", 0)
        }
    }
    return driver
}

actual fun getKelpDatabaseFilePath(dbName: String): String? = runCatching {
    File(getAppDataDirectoryPath(), dbName).absolutePath
}.getOrNull()
