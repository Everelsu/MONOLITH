package app.monolith.data.local

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Владелец соединения с зашифрованной базой открытого аккаунта.
 *
 * База существует ровно столько, сколько открыта сессия: [open] на
 * разблокировке, [close] на блокировке. Между ними файл на диске —
 * шифроблоб, а ключ живёт только в оперативной памяти.
 *
 * Репозитории берут DAO через [require] на каждую операцию, а не хранят их
 * у себя: иначе после блокировки в них остались бы ссылки на закрытую базу.
 */
@Singleton
class DatabaseProvider @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {

    @Volatile
    private var database: MonolithDatabase? = null

    @Volatile
    private var openAccountId: String? = null

    @Synchronized
    fun open(accountId: String, databaseKey: ByteArray): MonolithDatabase {
        close()
        return SqlCipherFactory.open(context, accountId, databaseKey).also {
            database = it
            openAccountId = accountId
        }
    }

    /**
     * @throws IllegalStateException если хранилище заблокировано — обращение
     * к данным при закрытой базе это ошибка в коде, а не штатный случай.
     */
    fun require(): MonolithDatabase =
        database ?: error("База закрыта: хранилище заблокировано")

    @Synchronized
    fun close() {
        database?.close()
        database = null
        openAccountId = null
    }

    /** Полное удаление базы аккаунта. Только по явному запросу пользователя. */
    @Synchronized
    fun destroy(accountId: String) {
        if (openAccountId == accountId) close()
        SqlCipherFactory.deleteDatabase(context, accountId)
    }
}
