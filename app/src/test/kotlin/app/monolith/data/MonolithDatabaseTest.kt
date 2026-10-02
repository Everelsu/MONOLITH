package app.monolith.data

import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import app.monolith.data.local.MonolithDatabase
import app.monolith.data.local.dao.ItemSort
import app.monolith.data.local.entity.AuditEventEntity
import app.monolith.data.local.entity.FolderEntity
import app.monolith.data.local.entity.ItemEntity
import app.monolith.data.local.entity.ItemTagCrossRef
import app.monolith.data.local.entity.PasswordHistoryEntity
import app.monolith.data.local.entity.TagEntity
import app.monolith.data.local.entity.VaultProfileEntity
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Схема базы: связи, каскады и запросы.
 *
 * Проверяется не «Room умеет вставлять строки», а что схема ведёт себя ровно
 * так, как заявлено в модели данных: папка при удалении **не** уносит записи,
 * а профиль — уносит всё.
 *
 * База поднимается в памяти и без SQLCipher: шифрование файла к логике
 * запросов отношения не имеет, а тесты от него стали бы вчетверо медленнее.
 */
@RunWith(RobolectricTestRunner::class)
class MonolithDatabaseTest {

    private lateinit var db: MonolithDatabase

    private val now = 1_800_000_000_000L

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            MonolithDatabase::class.java,
        )
            .allowMainThreadQueries()
            // SQLite по умолчанию не проверяет внешние ключи — без этого
            // каскады и SET NULL из схемы просто не сработают.
            .addCallback(object : RoomDatabase.Callback() {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    db.execSQL("PRAGMA foreign_keys = ON")
                }
            })
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `удаление папки не удаляет записи — они уезжают в Без папки`() = runTest {
        seedVault()
        db.folderDao().upsert(folder("f1", "Работа"))
        db.itemDao().upsert(item("i1", folderId = "f1"))

        db.folderDao().delete("f1")

        val item = db.itemDao().findById("i1")
        assertThat(item).isNotNull()
        // ON DELETE SET NULL: пароль ценнее группировки.
        assertThat(item!!.item.folderId).isNull()
    }

    @Test
    fun `удаление папки каскадом уносит вложенные папки`() = runTest {
        seedVault()
        db.folderDao().upsert(folder("root", "Работа"))
        db.folderDao().upsert(folder("child", "Клиенты", parentId = "root"))

        db.folderDao().delete("root")

        assertThat(db.folderDao().findById("child")).isNull()
    }

    @Test
    fun `удаление записи каскадом уносит её историю паролей`() = runTest {
        seedVault()
        db.itemDao().upsert(item("i1"))
        db.passwordHistoryDao().insert(
            PasswordHistoryEntity(
                itemId = "i1",
                password = "старый",
                strengthScore = 20,
                changedAt = now,
                reason = "MANUAL",
            ),
        )

        db.itemDao().purge("i1")

        assertThat(db.passwordHistoryDao().observeForItem("i1").first()).isEmpty()
    }

    @Test
    fun `обновление записи сохраняет её историю и теги`() = runTest {
        // Регрессия: upsert через INSERT OR REPLACE удалял строку перед
        // вставкой, и каскад стирал историю паролей и связи с тегами.
        seedVault()
        db.tagDao().upsert(tag("t1", "dev"))
        db.itemDao().upsert(item("i1"))
        db.itemDao().replaceTags("i1", listOf("t1"))
        db.passwordHistoryDao().insert(
            PasswordHistoryEntity(itemId = "i1", password = "старый", strengthScore = 20, changedAt = now, reason = "MANUAL"),
        )

        db.itemDao().upsert(item("i1", title = "Переименованная"))

        assertThat(db.passwordHistoryDao().observeForItem("i1").first()).hasSize(1)
        assertThat(db.itemDao().findById("i1")!!.tags.map(TagEntity::name)).containsExactly("dev")
    }

    @Test
    fun `переименование папки не выкидывает из неё записи`() = runTest {
        seedVault()
        db.folderDao().upsert(folder("f1", "Работа"))
        db.itemDao().upsert(item("i1", folderId = "f1"))

        db.folderDao().upsert(folder("f1", "Работа и учёба"))

        assertThat(db.itemDao().findById("i1")!!.item.folderId).isEqualTo("f1")
    }

    @Test
    fun `повторное сохранение профиля не стирает его записи`() = runTest {
        seedVault()
        db.itemDao().upsert(item("i1"))

        seedVault()

        assertThat(db.itemDao().findById("i1")).isNotNull()
    }

    @Test
    fun `удаление записи не уносит журнал — событию ставится NULL`() = runTest {
        seedVault()
        db.itemDao().upsert(item("i1"))
        db.auditDao().insert(
            AuditEventEntity(vaultId = VAULT_ID, itemId = "i1", type = "VIEW", createdAt = now),
        )

        db.itemDao().purge("i1")

        // Счётчик «частота использования» не должен врать из-за удалений.
        assertThat(db.auditDao().countSince(VAULT_ID, "VIEW", 0)).isEqualTo(1)
    }

    @Test
    fun `удаление профиля каскадом уносит всё, что за ним стоит`() = runTest {
        seedVault()
        db.folderDao().upsert(folder("f1", "Работа"))
        db.tagDao().upsert(tag("t1", "dev"))
        db.itemDao().upsert(item("i1", folderId = "f1"))
        db.itemDao().replaceTags("i1", listOf("t1"))

        db.vaultDao().delete(VAULT_ID)

        assertThat(db.itemDao().listAll(VAULT_ID)).isEmpty()
        assertThat(db.folderDao().listAll(VAULT_ID)).isEmpty()
        assertThat(db.tagDao().listAll(VAULT_ID)).isEmpty()
    }

    @Test
    fun `связь многие-ко-многим создаётся и снимается`() = runTest {
        seedVault()
        db.tagDao().upsert(tag("t1", "dev"))
        db.tagDao().upsert(tag("t2", "2fa"))
        db.itemDao().upsert(item("i1"))

        db.itemDao().replaceTags("i1", listOf("t1", "t2"))
        assertThat(db.itemDao().findById("i1")!!.tags.map(TagEntity::name))
            .containsExactly("dev", "2fa")

        db.itemDao().replaceTags("i1", listOf("t1"))
        assertThat(db.itemDao().findById("i1")!!.tags.map(TagEntity::name)).containsExactly("dev")

        db.itemDao().replaceTags("i1", emptyList())
        assertThat(db.itemDao().findById("i1")!!.tags).isEmpty()
    }

    @Test
    fun `удаление тега снимает связи, но записи остаются`() = runTest {
        seedVault()
        db.tagDao().upsert(tag("t1", "dev"))
        db.itemDao().upsert(item("i1"))
        db.itemDao().replaceTags("i1", listOf("t1"))

        db.tagDao().delete("t1")

        assertThat(db.itemDao().findById("i1")).isNotNull()
        assertThat(db.itemDao().findById("i1")!!.tags).isEmpty()
    }

    @Test
    fun `мягкое удаление убирает запись из списка, но оставляет в корзине`() = runTest {
        seedVault()
        db.itemDao().upsert(item("i1"))

        db.itemDao().moveToTrash("i1", now)

        assertThat(db.itemDao().observeAll(VAULT_ID).first()).isEmpty()
        assertThat(db.itemDao().observeTrash(VAULT_ID).first()).hasSize(1)

        db.itemDao().restoreFromTrash("i1", now + 1000)
        assertThat(db.itemDao().observeAll(VAULT_ID).first()).hasSize(1)
    }

    @Test
    fun `просроченная корзина вычищается, свежая остаётся`() = runTest {
        seedVault()
        db.itemDao().upsert(item("old"))
        db.itemDao().upsert(item("recent"))
        db.itemDao().moveToTrash("old", now - 40L * 24 * 60 * 60 * 1000)
        db.itemDao().moveToTrash("recent", now)

        val purged = db.itemDao().purgeExpired(VAULT_ID, now - 30L * 24 * 60 * 60 * 1000)

        assertThat(purged).isEqualTo(1)
        assertThat(db.itemDao().findById("old")).isNull()
        assertThat(db.itemDao().findById("recent")).isNotNull()
    }

    @Test
    fun `поиск находит по названию, логину и тегу — включая кириллицу`() = runTest {
        seedVault()
        db.tagDao().upsert(tag("t1", "почта", nameLower = "почта"))
        db.itemDao().upsert(item("i1", title = "Яндекс", username = "relsev@yandex.ru"))
        db.itemDao().replaceTags("i1", listOf("t1"))
        db.itemDao().upsert(item("i2", title = "GitHub", username = "relsev"))

        // Регистр снимается в Kotlin, поэтому «яндекс» находит «Яндекс».
        assertThat(search("яндекс").map { it.item.id }).containsExactly("i1")
        assertThat(search("github").map { it.item.id }).containsExactly("i2")
        assertThat(search("relsev").map { it.item.id }).containsExactly("i1", "i2")
        assertThat(search("почта").map { it.item.id }).containsExactly("i1")
        assertThat(search("несуществующее")).isEmpty()
    }

    @Test
    fun `фильтры складываются по И, а не по ИЛИ`() = runTest {
        seedVault()
        db.itemDao().upsert(item("weak-login", type = "LOGIN", score = 20))
        db.itemDao().upsert(item("strong-login", type = "LOGIN", score = 95))
        db.itemDao().upsert(item("weak-card", type = "CARD", score = 20))

        val weakLogins = search(types = listOf("LOGIN"), onlyWeak = 1)

        assertThat(weakLogins.map { it.item.id }).containsExactly("weak-login")
    }

    @Test
    fun `повторяющиеся пароли находятся группировкой в SQL`() = runTest {
        seedVault()
        db.itemDao().upsert(item("a", password = "monolith2024"))
        db.itemDao().upsert(item("b", password = "monolith2024"))
        db.itemDao().upsert(item("c", password = "уникальный"))

        assertThat(db.itemDao().listReusedPasswords(VAULT_ID)).containsExactly("monolith2024")
        assertThat(search(onlyReused = 1).map { it.item.id }).containsExactly("a", "b")
    }

    @Test
    fun `сортировка по названию и по стойкости работает`() = runTest {
        seedVault()
        db.itemDao().upsert(item("b", title = "Яндекс", score = 90))
        db.itemDao().upsert(item("a", title = "Авито", score = 30))

        assertThat(search(sort = ItemSort.TITLE_ASC).map { it.item.title })
            .containsExactly("Авито", "Яндекс").inOrder()
        assertThat(search(sort = ItemSort.TITLE_DESC).map { it.item.title })
            .containsExactly("Яндекс", "Авито").inOrder()
        assertThat(search(sort = ItemSort.STRENGTH_ASC).map { it.item.score() })
            .containsExactly(30, 90).inOrder()
    }

    @Test
    fun `записи разных профилей не видят друг друга`() = runTest {
        seedVault()
        seedVault(id = DECOY_ID, type = "DECOY")
        db.itemDao().upsert(item("main-item"))
        db.itemDao().upsert(item("decoy-item", vaultId = DECOY_ID))

        // Разделение профилей держится на фильтре по vault_id в каждом
        // запросе, а не на условии в интерфейсе.
        assertThat(db.itemDao().listAll(VAULT_ID).map(ItemEntity::id))
            .containsExactly("main-item")
        assertThat(db.itemDao().listAll(DECOY_ID).map(ItemEntity::id))
            .containsExactly("decoy-item")
    }

    @Test
    fun `счётчик записей в папке считает только живые`() = runTest {
        seedVault()
        db.folderDao().upsert(folder("f1", "Работа"))
        db.itemDao().upsert(item("i1", folderId = "f1"))
        db.itemDao().upsert(item("i2", folderId = "f1"))
        db.itemDao().moveToTrash("i2", now)

        val counts = db.folderDao().observeWithCounts(VAULT_ID).first()

        assertThat(counts.first { it.id == "f1" }.itemCount).isEqualTo(1)
    }

    @Test
    fun `история паролей подрезается до заданного числа`() = runTest {
        seedVault()
        db.itemDao().upsert(item("i1"))
        repeat(25) { index ->
            db.passwordHistoryDao().insert(
                PasswordHistoryEntity(
                    itemId = "i1",
                    password = "пароль-$index",
                    strengthScore = 50,
                    changedAt = now + index,
                    reason = "MANUAL",
                ),
            )
        }

        db.passwordHistoryDao().trim("i1", keep = 20)

        assertThat(db.passwordHistoryDao().observeForItem("i1").first()).hasSize(20)
    }

    @Test
    fun `конфликтующие версии помечают запись для бейджа`() = runTest {
        seedVault()
        db.itemDao().upsert(item("i1"))
        db.passwordHistoryDao().insert(
            PasswordHistoryEntity(
                itemId = "i1",
                password = "проигравшая версия",
                strengthScore = 60,
                changedAt = now,
                reason = "SYNC_CONFLICT",
            ),
        )

        assertThat(db.passwordHistoryDao().observeConflictedItemIds(VAULT_ID).first())
            .containsExactly("i1")
    }

    // ── Помощники ───────────────────────────────────────────────────────────

    private fun ItemEntity.score() = strengthScore

    private suspend fun seedVault(id: Long = VAULT_ID, type: String = "MAIN") {
        db.vaultDao().upsert(
            VaultProfileEntity(
                id = id,
                type = type,
                remoteUserId = null,
                email = "relsev@monolith.app",
                createdAt = now,
            ),
        )
    }

    private suspend fun search(
        query: String = "",
        types: List<String> = emptyList(),
        onlyWeak: Int = 0,
        onlyReused: Int = 0,
        sort: ItemSort = ItemSort.TITLE_ASC,
    ) = db.itemDao().observeFiltered(
        vaultId = VAULT_ID,
        query = query,
        types = types,
        typeCount = types.size,
        tagIds = emptyList(),
        tagCount = 0,
        folderFilter = 0,
        folderId = null,
        onlyWeak = onlyWeak,
        onlyReused = onlyReused,
        onlyStale = 0,
        onlyFavorite = 0,
        onlyTotp = 0,
        staleBefore = 0,
        sort = sort.name,
    ).first()

    private fun folder(id: String, name: String, parentId: String? = null) = FolderEntity(
        id = id,
        vaultId = VAULT_ID,
        parentId = parentId,
        name = name,
    )

    private fun tag(id: String, name: String, nameLower: String = name) = TagEntity(
        id = id,
        vaultId = VAULT_ID,
        name = name,
        nameLower = nameLower,
    )

    private fun item(
        id: String,
        vaultId: Long = VAULT_ID,
        title: String = "Запись $id",
        username: String? = "user",
        password: String? = "пароль-$id",
        type: String = "LOGIN",
        folderId: String? = null,
        score: Int = 50,
    ) = ItemEntity(
        id = id,
        vaultId = vaultId,
        folderId = folderId,
        type = type,
        title = title,
        username = username,
        password = password,
        url = null,
        note = null,
        totpSecret = null,
        customFields = null,
        searchBlob = listOfNotNull(title, username).joinToString(" ").lowercase(),
        titleLower = title.lowercase(),
        strengthScore = score,
        isFavorite = false,
        createdAt = now,
        updatedAt = now,
        passwordUpdatedAt = now,
        deletedAt = null,
        revision = 0,
        isDirty = true,
    )

    private companion object {
        const val VAULT_ID = 1L
        const val DECOY_ID = 2L
    }
}
