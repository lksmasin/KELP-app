package page.kelp.core.storage

import app.cash.sqldelight.db.SqlDriver

expect fun createKelpSqlDriver(dbName: String = "kelp_v2.db", inMemory: Boolean = false): SqlDriver
