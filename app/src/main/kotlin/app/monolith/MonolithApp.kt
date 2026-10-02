package app.monolith

import android.app.Application
import app.monolith.data.local.SqlCipherFactory
import dagger.hilt.android.HiltAndroidApp

/**
 * Точка входа.
 *
 * BouncyCastle сознательно не регистрируется как JCE-провайдер: HKDF и X25519
 * вызываются напрямую через его lightweight API, а на Android под именем `BC`
 * уже сидит урезанный системный провайдер, подменять который — известный
 * способ сломать чужой код в процессе.
 */
@HiltAndroidApp
class MonolithApp : Application() {

    override fun onCreate() {
        super.onCreate()

        // Нативная библиотека SQLCipher грузится заранее: иначе её загрузка
        // добавилась бы к и без того небыстрой разблокировке.
        SqlCipherFactory.loadLibraries()
    }
}
