package app.monolith.data.local

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

/**
 * Открывает [MonolithDatabase] под SQLCipher.
 *
 * Ключ — случайный ключ аккаунта, развёрнутый мастер-паролем; на диске он
 * лежит только в завёрнутом виде. Пока приложение заблокировано, файл базы —
 * это шифроблоб: у того, кто снял дамп с выключенного телефона, нет ничего.
 *
 * База живёт ровно столько, сколько открыта сессия. При блокировке
 * соединение закрывается, а ключ затирается.
 */
object SqlCipherFactory {

    @Volatile
    private var librariesLoaded = false

    /**
     * Нативная библиотека грузится один раз на процесс.
     *
     * Отдельный метод, чтобы вызвать его заранее, на старте приложения:
     * иначе первая загрузка добавилась бы к и без того долгой разблокировке.
     */
    @Synchronized
    fun loadLibraries() {
        if (librariesLoaded) return
        System.loadLibrary("sqlcipher")
        librariesLoaded = true
    }

    fun open(context: Context, accountId: String, passphrase: ByteArray): MonolithDatabase {
        loadLibraries()
        // SupportOpenHelperFactory забирает массив во владение и затирает его
        // после установки ключа, поэтому отдаём копию: оригинал ещё нужен
        // держателю сессии.
        val factory = SupportOpenHelperFactory(passphrase.copyOf())

        return Room.databaseBuilder(
            context.applicationContext,
            MonolithDatabase::class.java,
            fileName(accountId),
        )
            .openHelperFactory(factory)
            .addCallback(ForeignKeysCallback)
            // Схема закрытая: если файл вдруг не открывается штатной миграцией,
            // молча стирать хранилище паролей нельзя.
            .fallbackToDestructiveMigration(dropAllTables = false)
            .build()
    }

    /** У каждого аккаунта свой файл: базы разных аккаунтов не пересекаются. */
    fun fileName(accountId: String): String = "vault_$accountId.db"

    /**
     * Удаление базы аккаунта — только по явному запросу пользователя.
     */
    fun deleteDatabase(context: Context, accountId: String) {
        filesOf(context.applicationContext.getDatabasePath(fileName(accountId)))
            .filter(File::exists)
            .forEach(File::delete)
    }

    /**
     * Забирает базу однопользовательской версии под аккаунт [accountId].
     *
     * Раньше файл был один на устройство и назывался `monolith.db`.
     */
    fun adoptLegacyDatabase(context: Context, accountId: String) {
        val legacy = context.applicationContext.getDatabasePath(LEGACY_FILE_NAME)
        val target = context.applicationContext.getDatabasePath(fileName(accountId))
        filesOf(legacy).zip(filesOf(target))
            .filter { (from, _) -> from.exists() }
            .forEach { (from, to) -> from.renameTo(to) }
    }

    private fun filesOf(base: File) =
        listOf(base, File("${base.path}-wal"), File("${base.path}-shm"))

    private const val LEGACY_FILE_NAME = "monolith.db"

    /**
     * SQLite по умолчанию не проверяет внешние ключи — их нужно включать
     * на каждом соединении. Без этого каскады и `SET NULL` из схемы
     * не сработают вообще.
     */
    private object ForeignKeysCallback : androidx.room.RoomDatabase.Callback() {
        override fun onOpen(db: SupportSQLiteDatabase) {
            db.execSQL("PRAGMA foreign_keys = ON")
        }
    }
}
