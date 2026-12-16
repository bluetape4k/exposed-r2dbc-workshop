@file:OptIn(org.jetbrains.exposed.v1.dao.r2dbc.ExperimentalR2dbcDaoApi::class)

package consumer

import io.bluetape4k.assertions.assertFailsWith
import io.bluetape4k.assertions.shouldBeEmpty
import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.assertions.shouldBeNull
import io.bluetape4k.assertions.shouldBeSameInstanceAs
import io.bluetape4k.assertions.shouldBeTrue
import io.bluetape4k.assertions.shouldNotBeNull
import io.bluetape4k.exposed.r2dbc.dao.ExposedR2dbcDaoSupport
import io.bluetape4k.exposed.r2dbc.dao.ExposedR2dbcRepository
import io.bluetape4k.junit5.coroutines.runSuspendIO
import io.r2dbc.pool.ConnectionPool
import io.r2dbc.pool.ConnectionPoolConfiguration
import io.r2dbc.spi.ConnectionFactories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.vendors.H2Dialect
import org.jetbrains.exposed.v1.dao.r2dbc.ExperimentalR2dbcDaoApi
import org.jetbrains.exposed.v1.dao.r2dbc.LongEntity
import org.jetbrains.exposed.v1.dao.r2dbc.LongEntityClass
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import org.jetbrains.exposed.v1.r2dbc.transactions.TransactionManager
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.util.UUID

@OptIn(ExperimentalR2dbcDaoApi::class)
class Exposed161R2dbcDaoConsumerTest {
    @Test
    fun `published R2DBC DAO supports newSuspend relation Flow and attach`() = runSuspendIO {
        withH2Database { database ->
            val support = ExposedR2dbcDaoSupport(database)
            val detached = support.withTransaction {
                SchemaUtils.create(Parents, Children)
                val parent = ParentRepository.newSuspend { name = "before-attach" }
                ChildRepository.newSuspend {
                    name = "child"
                    this.parent.set(parent)
                }

                parent.children.toList().map { it.name } shouldBeEqualTo listOf("child")
                parent.children.count() shouldBeEqualTo 1L
                ParentRepository.count() shouldBeEqualTo 1L
                parent
            }

            support.withTransaction {
                ParentRepository.attach(detached)
                detached.name = "after-attach"
                ParentRepository.save(detached) shouldBeSameInstanceAs detached
            }

            support.withTransaction {
                ParentRepository.findById(detached.id.value)?.name shouldBeEqualTo "after-attach"
            }
        }
    }

    @Test
    fun `withTransaction rolls back DAO writes and keeps the caller database reusable`() = runSuspendIO {
        withH2Database { database ->
            val support = ExposedR2dbcDaoSupport(database)
            support.withTransaction { SchemaUtils.create(Parents, Children) }

            assertFailsWith<IllegalStateException> {
                support.withTransaction {
                    ParentRepository.newSuspend { name = "rolled-back" }
                    throw IllegalStateException("rollback")
                }
            }

            support.withTransaction { ParentRepository.count() } shouldBeEqualTo 0L
            support.withTransaction {
                ParentRepository.newSuspend { name = "reused" }
            }
            support.withTransaction { ParentRepository.count() } shouldBeEqualTo 1L
        }
    }

    @Test
    fun `published R2DBC DAO supports multiple ids update callbacks and reload flush`() = runSuspendIO {
        withH2Database { database ->
            val support = ExposedR2dbcDaoSupport(database)
            val repository = ParentRepository

            val ids = support.withTransaction {
                SchemaUtils.create(Parents, Children)
                val first = repository.newSuspend { name = "first" }
                val second = repository.newSuspend { name = "second" }
                val duplicate = repository.newSuspend { name = "duplicate" }
                repository.newSuspend { name = "duplicate" }
                Triple(first.id.value, second.id.value, duplicate.id.value)
            }

            support.withTransaction {
                repository.findByIds(listOf(ids.first, 404L, ids.first, ids.third))
                    .toList()
                    .map { it.id.value }
                    .sorted() shouldBeEqualTo listOf(ids.first, ids.third).sorted()
                repository.forIds(emptyList()).toList().shouldBeEmpty()

                repository.findByIdAndUpdate(ids.first) { name = "updated" }
                    .shouldNotBeNull()
                    .name shouldBeEqualTo "updated"
                repository.findSingleByAndUpdate({ Parents.name eq "updated" }) {
                    name = "single-updated"
                }?.name shouldBeEqualTo "single-updated"
                repository.findSingleByAndUpdate({ Parents.name eq "missing" }) {
                    name = "not-applied"
                }.shouldBeNull()
                repository.findSingleByAndUpdate({ Parents.name eq "duplicate" }) {
                    name = "not-applied"
                }.shouldBeNull()
            }

            support.withTransaction {
                val current = repository.findById(ids.first).shouldNotBeNull()
                current.name = "database-value"
            }

            support.withTransaction {
                val detached = repository.findById(ids.first).shouldNotBeNull()
                repository.reload(detached).shouldNotBeNull().name shouldBeEqualTo "database-value"

                val pending = repository.findById(ids.second).shouldNotBeNull()
                pending.name = "flushed"
                repository.reload(pending, flush = true).shouldNotBeNull().name shouldBeEqualTo "flushed"
            }

            support.withTransaction {
                repository.findAllAsList().map { it.name }.toSet() shouldBeEqualTo
                    setOf("database-value", "flushed", "duplicate")
                repository.count { Parents.name eq "duplicate" } shouldBeEqualTo 2L
            }
        }
    }

    @Test
    fun `Flow cancellation rolls back pending writes and returns the caller pool`() = runSuspendIO {
        val url = "r2dbc:h2:mem:///dao_consumer_pool_${UUID.randomUUID().toString().replace("-", "")};" +
            "DB_CLOSE_DELAY=-1;"
        val pool = ConnectionPool(
            ConnectionPoolConfiguration.builder(ConnectionFactories.get(url))
                .maxSize(1)
                .build(),
        )
        val database = R2dbcDatabase.connect(
            pool,
            R2dbcDatabaseConfig.Builder().apply {
                setUrl(url)
                explicitDialect = H2Dialect()
                defaultMaxAttempts = 1
            },
        )

        try {
            val support = ExposedR2dbcDaoSupport(database)
            val parentId = support.withTransaction {
                SchemaUtils.create(Parents, Children)
                val parent = ParentRepository.newSuspend { name = "committed-parent" }
                ChildRepository.newSuspend {
                    name = "committed-child"
                    this.parent.set(parent)
                }
                parent.id.value
            }

            val firstRow = CompletableDeferred<Unit>()
            val holdCollection = CompletableDeferred<Unit>()
            val job: Job = launch {
                support.withTransaction {
                    val parent = ParentRepository.findById(parentId).shouldNotBeNull()
                    ChildRepository.newSuspend {
                        name = "rolled-back-child"
                        this.parent.set(parent)
                    }
                    ParentRepository.findByIds(listOf(parentId)).collect {
                        firstRow.complete(Unit)
                        holdCollection.await()
                    }
                }
            }

            withTimeout(10_000) { firstRow.await() }
            job.cancelAndJoin()
            job.isCancelled.shouldBeTrue()

            withTimeout(10_000) {
                support.withTransaction {
                    ParentRepository.findById(parentId).shouldNotBeNull().children.toList()
                        .map { it.name } shouldBeEqualTo listOf("committed-child")
                    ParentRepository.newSuspend { name = "reused-parent" }
                }
            }
            support.withTransaction { ParentRepository.count() shouldBeEqualTo 2L }
        } finally {
            TransactionManager.closeAndUnregister(database)
            pool.dispose()
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "R2DBC_POSTGRESQL_URL", matches = "\\S+")
    fun `published R2DBC DAO contract runs sequentially on PostgreSQL`() = runSuspendIO {
        val url = requireNotNull(System.getenv("R2DBC_POSTGRESQL_URL")) {
            "R2DBC_POSTGRESQL_URL must point to a dedicated PostgreSQL database"
        }.trim()
        val database = R2dbcDatabase.connect(
            databaseConfig = R2dbcDatabaseConfig.Builder().apply {
                setUrl(url)
                defaultMaxAttempts = 1
            },
        )

        try {
            val support = ExposedR2dbcDaoSupport(database)
            support.withTransaction {
                SchemaUtils.create(Parents, Children)
                val parent = ParentRepository.newSuspend { name = "postgres-parent" }
                ChildRepository.newSuspend {
                    name = "postgres-child"
                    this.parent.set(parent)
                }

                ParentRepository.findByIds(listOf(parent.id.value, -1L)).toList().map { it.id.value } shouldBeEqualTo
                    listOf(parent.id.value)
                ParentRepository.findByIdAndUpdate(parent.id.value) { name = "postgres-updated" }
                    .shouldNotBeNull()
                    .name shouldBeEqualTo "postgres-updated"
                parent.children.toList().map { it.name } shouldBeEqualTo listOf("postgres-child")
            }
        } finally {
            TransactionManager.closeAndUnregister(database)
        }
    }

    private suspend fun withH2Database(block: suspend (R2dbcDatabase) -> Unit) {
        val database = R2dbcDatabase.connect(
            databaseConfig = R2dbcDatabaseConfig.Builder().apply {
                setUrl(
                    "r2dbc:h2:mem:///dao_consumer_" +
                        UUID.randomUUID().toString().replace("-", "") +
                        ";DB_CLOSE_DELAY=-1;",
                )
                defaultMaxAttempts = 1
            },
        )
        try {
            block(database)
        } finally {
            TransactionManager.closeAndUnregister(database)
        }
    }
}

private object Parents : LongIdTable("r2dbc_dao_consumer_parents") {
    val name = varchar("name", 100)
}

private object Children : LongIdTable("r2dbc_dao_consumer_children") {
    val parent = reference("parent_id", Parents)
    val name = varchar("name", 100)
}

class Parent(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<Parent>(Parents)

    var name by Parents.name
    val children by Child referrersOn Children.parent
}

class Child(id: EntityID<Long>) : LongEntity(id) {
    companion object : LongEntityClass<Child>(Children)

    var name by Children.name
    val parent by Parent referencedOn Children.parent
}

private object ParentRepository : ExposedR2dbcRepository<Parent, Long> {
    override val entityClass: LongEntityClass<Parent> = Parent
}

private object ChildRepository : ExposedR2dbcRepository<Child, Long> {
    override val entityClass: LongEntityClass<Child> = Child
}
