package app.monolith.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import app.monolith.data.local.dao.AuditDao
import app.monolith.data.local.dao.FolderDao
import app.monolith.data.local.dao.ItemDao
import app.monolith.data.local.dao.PasswordHistoryDao
import app.monolith.data.local.dao.SyncStateDao
import app.monolith.data.local.dao.TagDao
import app.monolith.data.local.dao.VaultDao
import app.monolith.data.local.entity.AuditEventEntity
import app.monolith.data.local.entity.FolderEntity
import app.monolith.data.local.entity.ItemEntity
import app.monolith.data.local.entity.ItemTagCrossRef
import app.monolith.data.local.entity.PasswordHistoryEntity
import app.monolith.data.local.entity.SyncStateEntity
import app.monolith.data.local.entity.TagEntity
import app.monolith.data.local.entity.VaultProfileEntity

/**
 * Локальная база — источник истины для приложения.
 *
 * Восемь таблиц со всеми видами связей, которые требует задание:
 * * один-ко-многим: `folder → item`, `item → password_history`,
 *   `item → audit_event`;
 * * многие-ко-многим: `item ↔ tag` через связующую `item_tag`;
 * * рекурсивная: `folder → folder` через `parent_id`.
 *
 * Файл базы зашифрован SQLCipher ключом, выведенным из мастер-пароля;
 * см. [SqlCipherFactory].
 */
@Database(
    entities = [
        VaultProfileEntity::class,
        FolderEntity::class,
        ItemEntity::class,
        TagEntity::class,
        ItemTagCrossRef::class,
        PasswordHistoryEntity::class,
        AuditEventEntity::class,
        SyncStateEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class MonolithDatabase : RoomDatabase() {

    abstract fun vaultDao(): VaultDao
    abstract fun itemDao(): ItemDao
    abstract fun folderDao(): FolderDao
    abstract fun tagDao(): TagDao
    abstract fun passwordHistoryDao(): PasswordHistoryDao
    abstract fun auditDao(): AuditDao
    abstract fun syncStateDao(): SyncStateDao
}
