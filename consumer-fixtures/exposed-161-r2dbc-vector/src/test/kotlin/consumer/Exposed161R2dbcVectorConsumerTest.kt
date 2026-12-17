package consumer

import io.bluetape4k.assertions.assertFailsWith
import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.assertions.shouldBeEmpty
import io.bluetape4k.assertions.shouldBeFalse
import io.bluetape4k.assertions.shouldBeInstanceOf
import io.bluetape4k.assertions.shouldBeNull
import io.bluetape4k.assertions.shouldContain
import io.bluetape4k.assertions.shouldBeTrue
import io.bluetape4k.exposed.mysql8.vector.MysqlVectorSupport
import io.bluetape4k.exposed.mysql8.vector.mysqlCosineDistance
import io.bluetape4k.exposed.mysql8.vector.mysqlVector
import io.bluetape4k.junit5.coroutines.runSuspendIO
import io.mockk.every
import io.mockk.mockk
import io.r2dbc.spi.ConnectionFactory
import io.r2dbc.spi.ConnectionFactories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jetbrains.exposed.v1.core.CustomFunction
import org.jetbrains.exposed.v1.core.DatabaseApi
import org.jetbrains.exposed.v1.core.InternalApi
import org.jetbrains.exposed.v1.core.QueryBuilder
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.TextColumnType
import org.jetbrains.exposed.v1.core.Transaction
import org.jetbrains.exposed.v1.core.Version
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.transactions.withThreadLocalTransaction
import org.jetbrains.exposed.v1.core.vendors.DatabaseDialect
import org.jetbrains.exposed.v1.core.vendors.MysqlDialect
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import org.jetbrains.exposed.v1.r2dbc.insert
import org.jetbrains.exposed.v1.r2dbc.select
import org.jetbrains.exposed.v1.r2dbc.selectAll
import org.jetbrains.exposed.v1.r2dbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.r2dbc.update
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.utility.DockerImageName

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Exposed161R2dbcVectorConsumerTest {

    private var container: GenericContainer<*>? = null
    private var database: R2dbcDatabase? = null

    @BeforeAll
    fun startMySql9WhenEnabled() {
        if (System.getenv("MYSQL_VECTOR_RUN") == "true") {
            val started: GenericContainer<*> = GenericContainer(
                DockerImageName.parse(System.getenv("MYSQL_VECTOR_IMAGE") ?: "mysql:9.0"),
            )
            started.withEnv(
                mapOf(
                    "MYSQL_DATABASE" to "bluetape_vector",
                    "MYSQL_USER" to "test",
                    "MYSQL_PASSWORD" to "test",
                    "MYSQL_ROOT_PASSWORD" to "root",
                ),
            )
            started.withExposedPorts(3306)
            started.waitingFor(Wait.forListeningPort())
            started.start()
            container = started
            val url = "r2dbc:mysql://test:test@${started.host}:${started.getMappedPort(3306)}/bluetape_vector"
            val connectionFactory: ConnectionFactory = ConnectionFactories.get(url)
            database = R2dbcDatabase.connect(
                connectionFactory,
                R2dbcDatabaseConfig.Builder().apply {
                    setUrl(url)
                    defaultMaxAttempts = 1
                },
            )
        }
    }

    @AfterAll
    fun stopMySql9() {
        database?.let(TransactionManager::closeAndUnregister)
        container?.stop()
    }

    @Test
    fun `published Vector API keeps table registration lazy and guards unsupported context`() = runSuspendIO {
        VectorRows.embedding.name shouldBeEqualTo "embedding"
        MysqlVectorSupport.isSupported().shouldBeFalse()

        val failure = assertFailsWith<IllegalStateException> {
            MysqlVectorSupport.requireSupported()
        }
        failure.message.orEmpty() shouldContain "active MySQL transaction"

        assertFailsWith<IllegalStateException> {
            VectorRows.embedding.mysqlCosineDistance(floatArrayOf(0f, 0f, 0f))
        }
    }

    @Test
    @OptIn(InternalApi::class)
    fun `unsupported MySQL version rejects SQL, literal, and parameter rendering`() {
        withMockDatabase(MysqlDialect(), Version(8, 4, 0)) {
            MysqlVectorSupport.isSupported().shouldBeFalse()
            assertFailsWith<IllegalStateException> { MysqlVectorSupport.requireSupported() }
            assertFailsWith<IllegalStateException> { VectorRows.embedding.columnType.sqlType() }
            assertFailsWith<IllegalStateException> {
                VectorRows.embedding.columnType.valueToString(floatArrayOf(0f, 0f, 0f))
            }
            assertFailsWith<IllegalStateException> {
                VectorRows.embedding.columnType.parameterMarker(floatArrayOf(0f, 0f, 0f))
            }
        }
    }

    @Test
    @OptIn(InternalApi::class)
    fun `unsupported dialect rejects SQL and distance expression rendering`() {
        withMockDatabase(mockk<DatabaseDialect>(), Version(9, 0, 0)) {
            MysqlVectorSupport.isSupported().shouldBeFalse()
            assertFailsWith<IllegalStateException> { VectorRows.embedding.columnType.sqlType() }
            assertFailsWith<IllegalStateException> {
                VectorRows.embedding.mysqlCosineDistance(floatArrayOf(0f, 0f, 0f))
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MYSQL_VECTOR_RUN", matches = "true")
    fun `MySQL 9 R2DBC vectors round trip and materialize Flow before transaction closes`() = runSuspendIO {
        withVectorTable {
            val original = floatArrayOf(0.1f, 0.2f, 0.3f)
            suspendTransaction(db = requireDatabase()) {
                VectorRows.insert {
                    it[id] = 1
                    it[embedding] = original
                    it[optionalEmbedding] = null
                }
            }

            suspendTransaction(db = requireDatabase()) {
                val row = VectorRows
                    .select(VectorRows.embeddingAsText, VectorRows.optionalEmbeddingAsText)
                    .toList()
                    .single()
                parseVector(row[VectorRows.embeddingAsText]) shouldBeEqualTo original
                parseVector(row[VectorRows.optionalEmbeddingAsText]).shouldBeNull()
            }

            val updated = floatArrayOf(0.4f, 0.5f, 0.6f)
            suspendTransaction(db = requireDatabase()) {
                VectorRows.update({ VectorRows.id eq 1 }) {
                    it[embedding] = updated
                } shouldBeEqualTo 1
                val row = VectorRows
                    .select(VectorRows.embeddingAsText)
                    .toList()
                    .single()
                parseVector(row[VectorRows.embeddingAsText]) shouldBeEqualTo updated
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MYSQL_VECTOR_RUN", matches = "true")
    fun `R2DBC cancellation rolls back work and keeps the caller database reusable`() = runSuspendIO {
        val db = requireDatabase()
        suspendTransaction(db = db) { SchemaUtils.create(VectorRows) }
        try {
            val actionStarted = CompletableDeferred<Unit>()
            val failure = CompletableDeferred<Throwable>()
            val hold = CompletableDeferred<Unit>()
            coroutineScope {
                val job: Job = launch {
                    try {
                        suspendTransaction(db = db) {
                            VectorRows.insert {
                                it[id] = 2
                                it[embedding] = floatArrayOf(0.7f, 0.8f, 0.9f)
                            }
                            actionStarted.complete(Unit)
                            hold.await()
                        }
                    } catch (error: Throwable) {
                        failure.complete(error)
                        throw error
                    }
                }
                withTimeout(10_000) { actionStarted.await() }
                withTimeout(10_000) { job.cancelAndJoin() }
                job.isCancelled.shouldBeTrue()
                withTimeout(10_000) { failure.await() }.shouldBeInstanceOf<CancellationException>()
            }

            suspendTransaction(db = db) {
                VectorRows.selectAll().toList().shouldBeEmpty()
            }
        } finally {
            suspendTransaction(db = db) { SchemaUtils.drop(VectorRows) }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MYSQL_VECTOR_RUN", matches = "true")
    fun `R2DBC DDL and distance SQL preserve the published contract`() = runSuspendIO {
        withVectorTable {
            suspendTransaction(db = requireDatabase()) {
                VectorRows.embedding.columnType.sqlType() shouldBeEqualTo "VECTOR(3)"
                VectorRows.createStatement().joinToString("\n") shouldContain "VECTOR(3)"

                val queryBuilder = QueryBuilder(prepared = true)
                VectorRows.embedding
                    .mysqlCosineDistance(floatArrayOf(0.1f, 0.2f, 0.3f))
                    .toQueryBuilder(queryBuilder)
                queryBuilder.toString() shouldContain "DISTANCE("
                queryBuilder.toString() shouldContain "'COSINE'"
            }
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MYSQL_VECTOR_RUN", matches = "true")
    fun `dimension mismatch is rejected before R2DBC execution`() = runSuspendIO {
        withVectorTable {
            val failure = assertFailsWith<IllegalArgumentException> {
                suspendTransaction(db = requireDatabase()) {
                    VectorRows.insert {
                        it[id] = 3
                        it[embedding] = floatArrayOf(1f, 2f)
                    }
                }
            }
            failure.message.orEmpty() shouldContain "dimension"
        }
    }

    private fun requireDatabase(): R2dbcDatabase = database ?: error("MYSQL_VECTOR_RUN=true is required")

    @OptIn(InternalApi::class)
    private fun withMockDatabase(dialect: DatabaseDialect, version: Version, block: () -> Unit) {
        val transaction = mockk<Transaction>()
        val database = mockk<DatabaseApi>()
        every { transaction.db } returns database
        every { transaction.transactionId } returns "vector-consumer-boundary"
        every { database.dialect } returns dialect
        every { database.version } returns version
        withThreadLocalTransaction(transaction, block)
    }

    private suspend fun withVectorTable(block: suspend () -> Unit) {
        val db = requireDatabase()
        suspendTransaction(db = db) { SchemaUtils.create(VectorRows) }
        try {
            block()
        } finally {
            suspendTransaction(db = db) { SchemaUtils.drop(VectorRows) }
        }
    }

    /**
     * asyncer R2DBC MySQL 1.4.1은 native VECTOR 결과를 UNKNOWN codec으로
     * 노출한다. MySQL text projection을 사용하면 저장은 게시된 VECTOR
     * column type으로 수행하면서 조회는 서버 변환 계약을 명시적으로
     * 검증할 수 있다.
     */
    private fun parseVector(value: String?): FloatArray? {
        if (value == null) return null
        return value
            .trim()
            .removePrefix("[")
            .removeSuffix("]")
            .split(',')
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map(String::toFloat)
            .toFloatArray()
    }

    private object VectorRows : Table("mysql_vector_r2dbc_consumer") {
        val id = integer("id")
        val embedding = mysqlVector("embedding", 3)
        val optionalEmbedding = mysqlVector("optional_embedding", 3).nullable()
        val embeddingAsText = CustomFunction<String?>("VECTOR_TO_STRING", TextColumnType(), embedding)
        val optionalEmbeddingAsText = CustomFunction<String?>("VECTOR_TO_STRING", TextColumnType(), optionalEmbedding)

        override val primaryKey = PrimaryKey(id)
    }
}
