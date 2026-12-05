@file:OptIn(org.jetbrains.exposed.v1.dao.r2dbc.ExperimentalR2dbcDaoApi::class)

package consumer

import io.bluetape4k.assertions.assertFailsWith
import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.assertions.shouldBeSameInstanceAs
import io.bluetape4k.junit5.coroutines.runSuspendIO
import kotlinx.coroutines.flow.count
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.dao.id.LongIdTable
import org.jetbrains.exposed.v1.dao.r2dbc.ExperimentalR2dbcDaoApi
import org.jetbrains.exposed.v1.dao.r2dbc.LongEntity
import org.jetbrains.exposed.v1.dao.r2dbc.LongEntityClass
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import org.jetbrains.exposed.v1.r2dbc.transactions.TransactionManager
import io.bluetape4k.exposed.r2dbc.dao.ExposedR2dbcDaoSupport
import io.bluetape4k.exposed.r2dbc.dao.ExposedR2dbcRepository
import org.junit.jupiter.api.Test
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
