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

                exerciseIdWrappers("h2")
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

                exerciseIdWrappers("postgres")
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

private suspend fun exerciseIdWrappers(prefix: String) {
    val kotlinUuids = List(3) { index ->
        KotlinUuidRow.newSuspend { name = "$prefix-kotlin-$index" }
    }
    val javaUuids = List(3) { index ->
        JavaUuidRow.newSuspend { name = "$prefix-java-$index" }
    }
    val base62s = List(3) { index ->
        Base62Row.newSuspend { name = "$prefix-base62-$index" }
    }
    val ulids = List(3) { index ->
        UlidRow.newSuspend { name = "$prefix-ulid-$index" }
    }
    val ksuids = List(3) { index ->
        KsuidRow.newSuspend { name = "$prefix-ksuid-$index" }
    }
    val ksuidMillis = List(3) { index ->
        KsuidMillisRow.newSuspend { name = "$prefix-ksuid-millis-$index" }
    }
    val snowflakes = List(3) { index ->
        SnowflakeRow.newSuspend { name = "$prefix-snowflake-$index" }
    }

    KotlinUuidRow.findById(kotlinUuids.first().id).shouldNotBeNull().name shouldBeEqualTo "$prefix-kotlin-0"
    JavaUuidRow.findById(javaUuids.first().id).shouldNotBeNull().name shouldBeEqualTo "$prefix-java-0"
    Base62Row.findById(base62s.first().id).shouldNotBeNull().name shouldBeEqualTo "$prefix-base62-0"
    UlidRow.findById(ulids.first().id).shouldNotBeNull().name shouldBeEqualTo "$prefix-ulid-0"
    KsuidRow.findById(ksuids.first().id).shouldNotBeNull().name shouldBeEqualTo "$prefix-ksuid-0"
    KsuidMillisRow.findById(ksuidMillis.first().id).shouldNotBeNull().name shouldBeEqualTo "$prefix-ksuid-millis-0"
    SnowflakeRow.findById(snowflakes.first().id).shouldNotBeNull().name shouldBeEqualTo "$prefix-snowflake-0"
    snowflakes.forEach { it.id.value shouldBeGreaterThan 0L }

    KotlinUuidRow.all().orderBy(KotlinUuidRows.id to SortOrder.ASC).toList().map { it.id.value } shouldBeEqualTo
        kotlinUuids.map { it.id.value }.sorted()
    JavaUuidRow.all().orderBy(JavaUuidRows.id to SortOrder.ASC).toList().map { it.id.value } shouldBeEqualTo
        javaUuids.map { it.id.value }.sorted()
    Base62Row.all().orderBy(Base62Rows.id to SortOrder.ASC).toList().map { it.id.value } shouldBeEqualTo
        base62s.map { it.id.value }.sorted()
    UlidRow.all().orderBy(UlidRows.id to SortOrder.ASC).toList().map { it.id.value } shouldBeEqualTo
        ulids.map { it.id.value }.sorted()
    KsuidRow.all().orderBy(KsuidRows.id to SortOrder.ASC).toList().map { it.id.value } shouldBeEqualTo
        ksuids.map { it.id.value }.sorted()
    KsuidMillisRow.all().orderBy(KsuidMillisRows.id to SortOrder.ASC).toList().map { it.id.value } shouldBeEqualTo
        ksuidMillis.map { it.id.value }.sorted()
    SnowflakeRow.all().orderBy(SnowflakeRows.id to SortOrder.ASC).toList().map { it.id.value } shouldBeEqualTo
        snowflakes.map { it.id.value }.sorted()

    KotlinUuidRow.forIds(kotlinUuids.map { it.id.value }).toList().map { it.id.value }.toSet() shouldBeEqualTo
        kotlinUuids.map { it.id.value }.toSet()
    JavaUuidRow.forIds(javaUuids.map { it.id.value }).toList().map { it.id.value }.toSet() shouldBeEqualTo
        javaUuids.map { it.id.value }.toSet()
    Base62Row.forIds(base62s.map { it.id.value }).toList().map { it.id.value }.toSet() shouldBeEqualTo
        base62s.map { it.id.value }.toSet()
    UlidRow.forIds(ulids.map { it.id.value }).toList().map { it.id.value }.toSet() shouldBeEqualTo
        ulids.map { it.id.value }.toSet()
    KsuidRow.forIds(ksuids.map { it.id.value }).toList().map { it.id.value }.toSet() shouldBeEqualTo
        ksuids.map { it.id.value }.toSet()
    KsuidMillisRow.forIds(ksuidMillis.map { it.id.value }).toList().map { it.id.value }.toSet() shouldBeEqualTo
        ksuidMillis.map { it.id.value }.toSet()
    SnowflakeRow.forIds(snowflakes.map { it.id.value }).toList().map { it.id.value }.toSet() shouldBeEqualTo
        snowflakes.map { it.id.value }.toSet()

    kotlinUuids.last().delete()
    javaUuids.last().delete()
    base62s.last().delete()
    ulids.last().delete()
    ksuids.last().delete()
    ksuidMillis.last().delete()
    snowflakes.last().delete()
    KotlinUuidRow.findById(kotlinUuids.last().id) shouldBeEqualTo null
    JavaUuidRow.findById(javaUuids.last().id) shouldBeEqualTo null
    Base62Row.findById(base62s.last().id) shouldBeEqualTo null
    UlidRow.findById(ulids.last().id) shouldBeEqualTo null
    KsuidRow.findById(ksuids.last().id) shouldBeEqualTo null
    KsuidMillisRow.findById(ksuidMillis.last().id) shouldBeEqualTo null
    SnowflakeRow.findById(snowflakes.last().id) shouldBeEqualTo null

    val parent = RelationshipParent.newSuspend { name = "$prefix-parent" }
    val child = RelationshipChild.newSuspend {
        name = "$prefix-child"
        this.parent.set(parent)
    }
    parent.children.toList().map { it.name } shouldBeEqualTo listOf("$prefix-child")
    child.parent().id shouldBeEqualTo parent.id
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
