package consumer

import io.bluetape4k.assertions.assertFailsWith
import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.assertions.shouldBeSameInstanceAs
import io.bluetape4k.assertions.shouldBeTrue
import io.bluetape4k.exposed.core.repository.OptimisticLockConflictException
import io.bluetape4k.exposed.core.repository.OptimisticLockMissingRowException
import io.bluetape4k.exposed.core.repository.VersionedRecord
import io.bluetape4k.exposed.r2dbc.repository.R2dbcRepository
import io.bluetape4k.exposed.r2dbc.repository.updateByIdOptimistic
import io.bluetape4k.junit5.coroutines.runSuspendIO
import io.r2dbc.spi.IsolationLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.BatchInsertStatement
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import org.jetbrains.exposed.v1.r2dbc.insertAndGetId
import org.jetbrains.exposed.v1.r2dbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class R2dbcOptimisticLockConsumerTest {

    @Test
    fun `published repository updates a VersionedRecord atomically`() = runSuspendIO {
        withH2Database { database ->
            suspendTransaction(db = database) {
                SchemaUtils.create(VersionedTable)
                val id = VersionedRepository.insert()
                val loaded = VersionedRepository.findById(id)

                VersionedRepository.updateByIdOptimistic(
                    record = loaded,
                    versionColumn = VersionedTable.version,
                    nextVersion = loaded.version + 1,
                ) {
                    it[VersionedTable.title] = "updated"
                } shouldBeEqualTo 1

                val updated = VersionedRepository.findById(id)
                updated.title shouldBeEqualTo "updated"
                updated.version shouldBeEqualTo 1
            }
        }
    }

    @Test
    fun `stale and missing writers receive typed conflict exceptions`() = runSuspendIO {
        withH2Database { database ->
            suspendTransaction(db = database) {
                SchemaUtils.create(VersionedTable)
                val id = VersionedRepository.insert()
                val stale = VersionedRepository.findById(id)

                VersionedRepository.updateByIdOptimistic(
                    record = stale,
                    versionColumn = VersionedTable.version,
                    nextVersion = stale.version + 1,
                ) {
                    it[VersionedTable.title] = "winner"
                }

                val conflict = assertFailsWith<OptimisticLockConflictException> {
                    VersionedRepository.updateByIdOptimistic(
                        record = stale,
                        versionColumn = VersionedTable.version,
                        nextVersion = stale.version + 1,
                    ) {
                        it[VersionedTable.title] = "stale"
                    }
                }
                conflict.entityId shouldBeEqualTo id
                conflict.expectedVersion shouldBeEqualTo 0
                conflict.actualVersion shouldBeEqualTo 1

                val missing = assertFailsWith<OptimisticLockMissingRowException> {
                    VersionedRepository.updateByIdOptimistic(
                        id = 404L,
                        versionColumn = VersionedTable.version,
                        expectedVersion = 0,
                        nextVersion = 1,
                    ) {
                        it[VersionedTable.title] = "missing"
                    }
                }
                missing.entityId shouldBeEqualTo 404L
            }
        }
    }

    @Test
    fun `two R2DBC writers allow only one update for a loaded version`() = runSuspendIO {
        withSharedH2Database { database, url ->
            val id = suspendTransaction(db = database) {
                SchemaUtils.create(VersionedTable)
                VersionedRepository.insert()
            }

            val first = newDatabase(url, IsolationLevel.READ_COMMITTED)
            val second = newDatabase(url, IsolationLevel.READ_COMMITTED)
            try {
                val firstReady = CompletableDeferred<Unit>()
                val secondReady = CompletableDeferred<Unit>()
                val outcomes = withTimeout(15.seconds) {
                    coroutineScope {
                        listOf(first, second).mapIndexed { index, writer ->
                            async(Dispatchers.IO) {
                                runCatching {
                                    suspendTransaction(db = writer) {
                                        val loaded = VersionedRepository.findById(id)
                                        if (index == 0) {
                                            firstReady.complete(Unit)
                                            secondReady.await()
                                        } else {
                                            secondReady.complete(Unit)
                                            firstReady.await()
                                        }
                                        VersionedRepository.updateByIdOptimistic(
                                            record = loaded,
                                            versionColumn = VersionedTable.version,
                                            nextVersion = loaded.version + 1,
                                        ) {
                                            it[VersionedTable.title] = "writer-$index"
                                        }
                                    }
                                }
                            }
                        }.awaitAll()
                    }
                }

                outcomes.count { it.isSuccess } shouldBeEqualTo 1
                outcomes.count { it.exceptionOrNull() is OptimisticLockConflictException } shouldBeEqualTo 1
                val record = suspendTransaction(db = database) { VersionedRepository.findById(id) }
                record.version shouldBeEqualTo 1
                (record.title in setOf("writer-0", "writer-1")).shouldBeTrue()
            } finally {
                closeDatabase(first)
                closeDatabase(second)
            }
        }
    }

    @Test
    fun `caller transaction rollback keeps the committed winner and retry uses fresh version`() = runSuspendIO {
        withSharedH2Database { database, url ->
            val id = suspendTransaction(db = database) {
                SchemaUtils.create(VersionedTable)
                VersionedRepository.insert()
            }

            val winner = newDatabase(url)
            val retry = newDatabase(url)
            try {
                suspendTransaction(db = winner) {
                    VersionedRepository.updateByIdOptimistic(
                        id = id,
                        versionColumn = VersionedTable.version,
                        expectedVersion = 0,
                        nextVersion = 1,
                    ) {
                        it[VersionedTable.title] = "winner"
                    }
                }

                assertFailsWith<OptimisticLockConflictException> {
                    suspendTransaction(db = retry) {
                        VersionedTable.update({ VersionedTable.id eq id }) {
                            it[VersionedTable.title] = "uncommitted"
                        }
                        VersionedRepository.updateByIdOptimistic(
                            id = id,
                            versionColumn = VersionedTable.version,
                            expectedVersion = 0,
                            nextVersion = 1,
                        ) {
                            it[VersionedTable.title] = "stale"
                        }
                    }
                }

                suspendTransaction(db = retry) {
                    val latest = VersionedRepository.findById(id)
                    VersionedRepository.updateByIdOptimistic(
                        record = latest,
                        versionColumn = VersionedTable.version,
                        nextVersion = latest.version + 1,
                    ) {
                        it[VersionedTable.title] = "retry"
                    }
                }

                val record = suspendTransaction(db = database) { VersionedRepository.findById(id) }
                record.title shouldBeEqualTo "retry"
                record.version shouldBeEqualTo 2
            } finally {
                closeDatabase(winner)
                closeDatabase(retry)
            }
        }
    }

    @Test
    fun `cancellation from the update callback is propagated unchanged`() = runSuspendIO {
        withH2Database { database ->
            suspendTransaction(db = database) {
                SchemaUtils.create(VersionedTable)
                val id = VersionedRepository.insert()
                val cancellation = CancellationException("optimistic consumer cancelled")

                val observed = assertFailsWith<CancellationException> {
                    VersionedRepository.updateByIdOptimistic(
                        id = id,
                        versionColumn = VersionedTable.version,
                        expectedVersion = 0,
                        nextVersion = 1,
                    ) {
                        throw cancellation
                    }
                }

                observed shouldBeSameInstanceAs cancellation
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "R2DBC_POSTGRESQL_URL", matches = "\\S+")
    fun `published optimistic repository contract runs sequentially on PostgreSQL`() = runSuspendIO {
        val url = requireNotNull(System.getenv("R2DBC_POSTGRESQL_URL")) {
            "R2DBC_POSTGRESQL_URL must point to a dedicated PostgreSQL database"
        }.trim()
        val database = newDatabase(url)
        try {
            suspendTransaction(db = database) {
                SchemaUtils.create(VersionedTable)
                val id = VersionedRepository.insert("postgres-${UUID.randomUUID()}")
                val loaded = VersionedRepository.findById(id)
                VersionedRepository.updateByIdOptimistic(
                    record = loaded,
                    versionColumn = VersionedTable.version,
                    nextVersion = loaded.version + 1,
                ) {
                    it[VersionedTable.title] = "postgres-updated"
                }

                val updated = VersionedRepository.findById(id)
                updated.title shouldBeEqualTo "postgres-updated"
                updated.version shouldBeEqualTo 1
            }
        } finally {
            closeDatabase(database)
        }
    }

    private suspend fun withH2Database(block: suspend (R2dbcDatabase) -> Unit) {
        val database = newDatabase(h2Url())
        try {
            block(database)
        } finally {
            closeDatabase(database)
        }
    }

    private suspend fun withSharedH2Database(block: suspend (R2dbcDatabase, String) -> Unit) {
        val url = h2Url()
        val database = newDatabase(url)
        try {
            block(database, url)
        } finally {
            closeDatabase(database)
        }
    }

    private fun h2Url(): String =
        "r2dbc:h2:mem:///optimistic_consumer_${UUID.randomUUID().toString().replace("-", "")};DB_CLOSE_DELAY=-1;"

    private fun newDatabase(url: String, isolationLevel: IsolationLevel? = null): R2dbcDatabase =
        R2dbcDatabase.connect(
            databaseConfig = R2dbcDatabaseConfig.Builder().apply {
                setUrl(url)
                defaultMaxAttempts = 1
                if (isolationLevel != null) {
                    defaultR2dbcIsolationLevel = isolationLevel
                }
            },
        )

    private fun closeDatabase(database: R2dbcDatabase) {
        TransactionManager.closeAndUnregister(database)
    }
}

private object VersionedTable: LongIdTable("r2dbc_optimistic_consumer_items") {
    val title = varchar("title", 255)
    val version = integer("version").default(0)
}

private data class VersionedRow(
    val id: Long = 0L,
    val title: String,
    override val version: Int = 0,
): VersionedRecord<Int>

private object VersionedRepository: R2dbcRepository<Long, VersionedRow> {
    override val table = VersionedTable

    override fun extractId(entity: VersionedRow): Long = entity.id

    override suspend fun ResultRow.toEntity(): VersionedRow = VersionedRow(
        id = this[VersionedTable.id].value,
        title = this[VersionedTable.title],
        version = this[VersionedTable.version],
    )

    override fun BatchInsertStatement.bindSave(entity: VersionedRow) {
        this[VersionedTable.title] = entity.title
        this[VersionedTable.version] = entity.version
    }

    suspend fun insert(title: String = "original"): Long =
        VersionedTable.insertAndGetId {
            it[VersionedTable.title] = title
            it[VersionedTable.version] = 0
        }.value
}
