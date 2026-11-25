package page.kelp.core.storage

import android.content.Context
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

object AndroidSqlDriverContext {
    @Volatile
    var appContext: Context? = null
}

actual fun createKelpSqlDriver(dbName: String, inMemory: Boolean): SqlDriver {
    val context = AndroidSqlDriverContext.appContext
        ?: throw IllegalStateException("AndroidSqlDriverContext.appContext must be initialized before creating SqlDriver")
    val nameOrNull = if (inMemory) null else dbName
    return AndroidSqliteDriver(
        schema = KelpDatabaseSchema,
        context = context,
        name = nameOrNull
    )
}

actual fun getKelpDatabaseFilePath(dbName: String): String? = runCatching {
    AndroidSqlDriverContext.appContext?.getDatabasePath(dbName)?.absolutePath
}.getOrNull()
