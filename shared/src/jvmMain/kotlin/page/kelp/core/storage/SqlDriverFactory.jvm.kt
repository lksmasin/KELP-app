package page.kelp.core.storage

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
    KelpDatabaseSchema.create(driver)
    return driver
}

actual fun getKelpDatabaseFilePath(dbName: String): String? = runCatching {
    File(getAppDataDirectoryPath(), dbName).absolutePath
}.getOrNull()
