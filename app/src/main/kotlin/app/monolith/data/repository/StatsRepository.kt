package app.monolith.data.repository

import app.monolith.core.crypto.VaultSession
import app.monolith.data.local.DatabaseProvider
import app.monolith.domain.model.VaultHealth
import app.monolith.domain.model.VaultType
import app.monolith.domain.usecase.CalculateVaultHealth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Статистика хранилища.
 *
 * Всё считается на живых данных: показатель пересчитывается сам, как только
 * меняется хоть одна запись. Именно поэтому «Исправить» на экране «Здоровье»
 * поднимает счёт сразу после сохранения — это не картинка, а вычисление.
 */
@Singleton
class StatsRepository @Inject constructor(
    private val databases: DatabaseProvider,
    private val session: VaultSession,
    private val items: ItemRepository,
    private val calculateHealth: CalculateVaultHealth,
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeHealth(): Flow<VaultHealth> =
        session.keys.flatMapLatest { keys ->
            // Пустой отчёт, а не тишина: иначе после блокировки в подписчиках
            // оставались бы цифры прошлой сессии.
            if (keys == null) return@flatMapLatest flowOf(VaultHealth.EMPTY)

            val itemsFlow = items.observeItems(ItemFilter())
            val duressFlow = databases.require().auditDao().observeLastDuressAt()

            combine(itemsFlow, duressFlow) { list, duressAt ->
                calculateHealth(
                    items = list,
                    reusedPasswords = list
                        .mapNotNull { it.password?.takeIf(String::isNotEmpty) }
                        .groupingBy { it }
                        .eachCount()
                        .filterValues { it > 1 }
                        .keys,
                    // Тревожный профиль не должен показывать, что кто-то входил
                    // по тревожному паролю: иначе изнутри него становится
                    // видно, что второе дно вообще существует.
                    duressAt = duressAt.takeIf { keys.vaultType == VaultType.MAIN },
                )
            }
        }

    /** Закрывает предупреждение о входе по тревожному паролю. */
    suspend fun acknowledgeDuress() {
        if (session.current?.vaultType != VaultType.MAIN) return
        databases.require().auditDao().clearDuress()
    }

    /** Сколько записей ждёт отправки — строка статуса синхронизации. */
    fun observePendingCount(): Flow<Int> = items.observePendingCount()

    /** Размер корзины — значение в строке настроек. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeTrashCount(): Flow<Int> = items.observeTrash().map { it.size }
}
