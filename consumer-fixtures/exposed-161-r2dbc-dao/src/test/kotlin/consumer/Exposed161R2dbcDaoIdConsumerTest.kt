@file:OptIn(
    org.jetbrains.exposed.v1.dao.r2dbc.ExperimentalR2dbcDaoApi::class,
    kotlin.uuid.ExperimentalUuidApi::class,
)

package consumer

import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.assertions.shouldBeGreaterThan
import io.bluetape4k.assertions.shouldBeSameInstanceAs
import io.bluetape4k.assertions.shouldNotBeNull
import io.bluetape4k.exposed.core.dao.id.KotlinUuidTable
import io.bluetape4k.exposed.core.dao.id.KsuidMillisTable
import io.bluetape4k.exposed.core.dao.id.KsuidTable
import io.bluetape4k.exposed.core.dao.id.SnowflakeIdTable
import io.bluetape4k.exposed.core.dao.id.TimebasedUUIDBase62Table
import io.bluetape4k.exposed.core.dao.id.TimebasedUUIDTable
import io.bluetape4k.exposed.core.dao.id.UlidTable
import io.bluetape4k.exposed.r2dbc.dao.id.JavaUuidEntity
import io.bluetape4k.exposed.r2dbc.dao.id.JavaUuidEntityClass
import io.bluetape4k.exposed.r2dbc.dao.id.JavaUuidEntityID
import io.bluetape4k.exposed.r2dbc.dao.id.KotlinUuidEntity
import io.bluetape4k.exposed.r2dbc.dao.id.KotlinUuidEntityClass
import io.bluetape4k.exposed.r2dbc.dao.id.KotlinUuidEntityID
import io.bluetape4k.exposed.r2dbc.dao.id.KsuidEntity
import io.bluetape4k.exposed.r2dbc.dao.id.KsuidEntityClass
import io.bluetape4k.exposed.r2dbc.dao.id.KsuidEntityID
import io.bluetape4k.exposed.r2dbc.dao.id.KsuidMillisEntity
import io.bluetape4k.exposed.r2dbc.dao.id.KsuidMillisEntityClass
import io.bluetape4k.exposed.r2dbc.dao.id.KsuidMillisEntityID
import io.bluetape4k.exposed.r2dbc.dao.id.SnowflakeIdEntity
import io.bluetape4k.exposed.r2dbc.dao.id.SnowflakeIdEntityClass
import io.bluetape4k.exposed.r2dbc.dao.id.SnowflakeIdEntityID
import io.bluetape4k.exposed.r2dbc.dao.id.TimebasedUUIDBase62Entity
import io.bluetape4k.exposed.r2dbc.dao.id.TimebasedUUIDBase62EntityClass
import io.bluetape4k.exposed.r2dbc.dao.id.TimebasedUUIDBase62EntityID
import io.bluetape4k.exposed.r2dbc.dao.id.UlidEntity
import io.bluetape4k.exposed.r2dbc.dao.id.UlidEntityClass
import io.bluetape4k.exposed.r2dbc.dao.id.UlidEntityID
import io.bluetape4k.junit5.coroutines.runSuspendIO
import kotlinx.coroutines.flow.toList
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.vendors.H2Dialect
import org.jetbrains.exposed.v1.dao.r2dbc.ExperimentalR2dbcDaoApi
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabaseConfig
import org.jetbrains.exposed.v1.r2dbc.SchemaUtils
import org.jetbrains.exposed.v1.r2dbc.transactions.TransactionManager
import org.jetbrains.exposed.v1.r2dbc.transactions.suspendTransaction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import java.util.UUID

/**
 * Exposed 1.6.1 published R2DBC DAO에서 후보 5 ID wrapper를 소비하는 계약입니다.
 *
 * 이 fixture는 root custom-entities DSL 예제와 분리하여 published graph, UUID ABI,
 * `newSuspend`/Flow 수명, 관계 및 정렬을 동시에 검증합니다.
 */
@OptIn(ExperimentalR2dbcDaoApi::class)
class Exposed161R2dbcDaoIdConsumerTest {

    @Test
    fun `published ID wrapper가 H2 R2DBC에서 생성 조회 관계 삭제와 정렬을 제공한다`() = runSuspendIO {
        withH2Database { database ->
            suspendTransaction(database) {
                SchemaUtils.create(
                    KotlinUuidRows,
                    JavaUuidRows,
                    Base62Rows,
                    UlidRows,
                    KsuidRows,
                    KsuidMillisRows,
                    SnowflakeRows,
                    RelationshipParents,
                    RelationshipChildren,
                )

                val kotlinUuid = KotlinUuidRow.newSuspend { name = "kotlin" }
                val javaUuid = JavaUuidRow.newSuspend { name = "java" }
                val base62 = Base62Row.newSuspend { name = "base62" }
                val ulid = UlidRow.newSuspend { name = "ulid" }
                val ksuid = KsuidRow.newSuspend { name = "ksuid" }
                val ksuidMillis = KsuidMillisRow.newSuspend { name = "ksuid-millis" }
                val snowflakes = List(3) { index ->
                    SnowflakeRow.newSuspend { name = "snowflake-$index" }
                }

                KotlinUuidRow.findById(kotlinUuid.id).shouldNotBeNull().name shouldBeEqualTo "kotlin"
                JavaUuidRow.findById(javaUuid.id).shouldNotBeNull().name shouldBeEqualTo "java"
                Base62Row.findById(base62.id).shouldNotBeNull().name shouldBeEqualTo "base62"
                UlidRow.findById(ulid.id).shouldNotBeNull().name shouldBeEqualTo "ulid"
                KsuidRow.findById(ksuid.id).shouldNotBeNull().name shouldBeEqualTo "ksuid"
                KsuidMillisRow.findById(ksuidMillis.id).shouldNotBeNull().name shouldBeEqualTo "ksuid-millis"
                SnowflakeRow.findById(snowflakes.first().id).shouldNotBeNull().name shouldBeEqualTo "snowflake-0"
                snowflakes.forEach { it.id.value shouldBeGreaterThan 0L }

                val sortedSnowflakeIds = SnowflakeRow
                    .all()
                    .orderBy(SnowflakeRows.id to SortOrder.ASC)
                    .toList()
                    .map { it.id.value }
                sortedSnowflakeIds shouldBeEqualTo snowflakes.map { it.id.value }.sorted()

                val parent = RelationshipParent.newSuspend { name = "parent" }
                RelationshipChild.newSuspend {
                    name = "child"
                    this.parent.set(parent)
                }
                parent.children.toList().map { it.name } shouldBeEqualTo listOf("child")

                Base62Row.forIds(listOf(base62.id.value, base62.id.value, "missing"))
                    .toList()
                    .map { it.id.value } shouldBeEqualTo listOf(base62.id.value)
                UlidRow.forIds(listOf(ulid.id.value)).toList().single().name shouldBeEqualTo "ulid"

                base62.delete()
                Base62Row.findById(base62.id) shouldBeEqualTo null
            }
        }
    }

    @Test
    fun `Kotlin UUID와 Java UUID wrapper는 서로 다른 EntityID ABI를 유지한다`() {
        KotlinUuidRow.table shouldBeSameInstanceAs KotlinUuidRows
        JavaUuidRow.table shouldBeSameInstanceAs JavaUuidRows
        KotlinUuidRow::class.java.simpleName shouldBeEqualTo "KotlinUuidRow"
        JavaUuidRow::class.java.simpleName shouldBeEqualTo "JavaUuidRow"
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "R2DBC_POSTGRESQL_URL", matches = "\\S+")
    fun `published ID wrapper contract runs sequentially on PostgreSQL`() = runSuspendIO {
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
            suspendTransaction(database) {
                dropStrategyTables()
                SchemaUtils.create(
                    KotlinUuidRows,
                    JavaUuidRows,
                    Base62Rows,
                    UlidRows,
                    KsuidRows,
                    KsuidMillisRows,
                    SnowflakeRows,
                    RelationshipParents,
                    RelationshipChildren,
                )

                val kotlinUuid = KotlinUuidRow.newSuspend { name = "postgres-kotlin" }
                val javaUuid = JavaUuidRow.newSuspend { name = "postgres-java" }
                val base62 = Base62Row.newSuspend { name = "postgres-base62" }
                val ulid = UlidRow.newSuspend { name = "postgres-ulid" }
                val ksuid = KsuidRow.newSuspend { name = "postgres-ksuid" }
                val ksuidMillis = KsuidMillisRow.newSuspend { name = "postgres-ksuid-millis" }
                val snowflakes = List(3) { index ->
                    SnowflakeRow.newSuspend { name = "postgres-snowflake-$index" }
                }

                KotlinUuidRow.forIds(listOf(kotlinUuid.id.value)).toList().single().name shouldBeEqualTo "postgres-kotlin"
                JavaUuidRow.findById(javaUuid.id).shouldNotBeNull().name shouldBeEqualTo "postgres-java"
                Base62Row.findById(base62.id).shouldNotBeNull().name shouldBeEqualTo "postgres-base62"
                UlidRow.findById(ulid.id).shouldNotBeNull().name shouldBeEqualTo "postgres-ulid"
                KsuidRow.findById(ksuid.id).shouldNotBeNull().name shouldBeEqualTo "postgres-ksuid"
                KsuidMillisRow.findById(ksuidMillis.id).shouldNotBeNull().name shouldBeEqualTo "postgres-ksuid-millis"
                SnowflakeRow.findById(snowflakes.first().id).shouldNotBeNull().name shouldBeEqualTo "postgres-snowflake-0"

                val parent = RelationshipParent.newSuspend { name = "postgres-parent" }
                RelationshipChild.newSuspend {
                    name = "postgres-child"
                    this.parent.set(parent)
                }
                parent.children.toList().map { it.name } shouldBeEqualTo listOf("postgres-child")

                base62.delete()
                Base62Row.findById(base62.id) shouldBeEqualTo null
            }
        } finally {
            try {
                suspendTransaction(database) { dropStrategyTables() }
            } finally {
                TransactionManager.closeAndUnregister(database)
            }
        }
    }

    private suspend fun withH2Database(block: suspend (R2dbcDatabase) -> Unit) {
        val database = R2dbcDatabase.connect(
            databaseConfig = R2dbcDatabaseConfig.Builder().apply {
                setUrl(
                    "r2dbc:h2:mem:///dao_id_consumer_" +
                        UUID.randomUUID().toString().replace("-", "") +
                        ";DB_CLOSE_DELAY=-1;",
                )
                explicitDialect = H2Dialect()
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

private suspend fun org.jetbrains.exposed.v1.r2dbc.R2dbcTransaction.dropStrategyTables() {
    SchemaUtils.drop(
        RelationshipChildren,
        RelationshipParents,
        SnowflakeRows,
        KsuidMillisRows,
        KsuidRows,
        UlidRows,
        Base62Rows,
        JavaUuidRows,
        KotlinUuidRows,
    )
}

private object KotlinUuidRows : KotlinUuidTable("consumer_kotlin_uuid") {
    val name = varchar("name", 40)
}

class KotlinUuidRow(id: KotlinUuidEntityID) : KotlinUuidEntity(id) {
    companion object : KotlinUuidEntityClass<KotlinUuidRow>(KotlinUuidRows)

    var name by KotlinUuidRows.name
}

private object JavaUuidRows : TimebasedUUIDTable("consumer_java_uuid") {
    val name = varchar("name", 40)
}

class JavaUuidRow(id: JavaUuidEntityID) : JavaUuidEntity(id) {
    companion object : JavaUuidEntityClass<JavaUuidRow>(JavaUuidRows)

    var name by JavaUuidRows.name
}

private object Base62Rows : TimebasedUUIDBase62Table("consumer_uuid_base62") {
    val name = varchar("name", 40)
}

class Base62Row(id: TimebasedUUIDBase62EntityID) : TimebasedUUIDBase62Entity(id) {
    companion object : TimebasedUUIDBase62EntityClass<Base62Row>(Base62Rows)

    var name by Base62Rows.name
}

private object UlidRows : UlidTable("consumer_ulid") {
    val name = varchar("name", 40)
}

class UlidRow(id: UlidEntityID) : UlidEntity(id) {
    companion object : UlidEntityClass<UlidRow>(UlidRows)

    var name by UlidRows.name
}

private object KsuidRows : KsuidTable("consumer_ksuid") {
    val name = varchar("name", 40)
}

class KsuidRow(id: KsuidEntityID) : KsuidEntity(id) {
    companion object : KsuidEntityClass<KsuidRow>(KsuidRows)

    var name by KsuidRows.name
}

private object KsuidMillisRows : KsuidMillisTable("consumer_ksuid_millis") {
    val name = varchar("name", 40)
}

class KsuidMillisRow(id: KsuidMillisEntityID) : KsuidMillisEntity(id) {
    companion object : KsuidMillisEntityClass<KsuidMillisRow>(KsuidMillisRows)

    var name by KsuidMillisRows.name
}

private object SnowflakeRows : SnowflakeIdTable("consumer_snowflake") {
    val name = varchar("name", 40)
}

class SnowflakeRow(id: SnowflakeIdEntityID) : SnowflakeIdEntity(id) {
    companion object : SnowflakeIdEntityClass<SnowflakeRow>(SnowflakeRows)

    var name by SnowflakeRows.name
}

private object RelationshipParents : KotlinUuidTable("consumer_id_parents") {
    val name = varchar("name", 40)
}

private object RelationshipChildren : KotlinUuidTable("consumer_id_children") {
    val parent = reference("parent_id", RelationshipParents)
    val name = varchar("name", 40)
}

class RelationshipParent(id: KotlinUuidEntityID) : KotlinUuidEntity(id) {
    companion object : KotlinUuidEntityClass<RelationshipParent>(RelationshipParents)

    var name by RelationshipParents.name
    val children by RelationshipChild referrersOn RelationshipChildren.parent
}

class RelationshipChild(id: KotlinUuidEntityID) : KotlinUuidEntity(id) {
    companion object : KotlinUuidEntityClass<RelationshipChild>(RelationshipChildren)

    var name by RelationshipChildren.name
    val parent by RelationshipParent referencedOn RelationshipChildren.parent
}
