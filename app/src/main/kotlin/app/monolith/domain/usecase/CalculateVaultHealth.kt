package app.monolith.domain.usecase

import app.monolith.domain.model.HealthIssue
import app.monolith.domain.model.HealthIssueKind
import app.monolith.domain.model.Item
import app.monolith.domain.model.ItemType
import app.monolith.domain.model.RiskLevel
import app.monolith.domain.model.StrengthBucket
import app.monolith.domain.model.VaultHealth

/**
 * Health Score хранилища.
 *
 * ```
 * score = 100
 *       − 5 × (найденных в утечках)
 *       − 4 × (повторяющихся)
 *       − 3 × (слабых)
 *       − 2 × (старше 180 дней)
 * ```
 *
 * Веса не случайны: утёкший пароль уже скомпрометирован, повтор превращает
 * одну утечку в несколько взломанных аккаунтов, слабость — это только риск,
 * а возраст сам по себе ничего не ломает.
 *
 * Одна запись может попасть сразу в несколько категорий, и штрафы
 * складываются — так и задумано: `qwerty123`, стоящий на трёх сайтах и не
 * менявшийся два года, действительно хуже, чем каждая из этих бед по
 * отдельности.
 */
class CalculateVaultHealth(
    private val breachIndex: BreachIndex,
) {

    operator fun invoke(
        items: List<Item>,
        reusedPasswords: Set<String>,
        duressAt: Long?,
        now: Long = System.currentTimeMillis(),
    ): VaultHealth {
        // Только логины с паролем. У карты в этом поле PIN из четырёх цифр —
        // он «слабый» по определению, и каждая карта роняла оценку хранилища.
        // Логин без пароля (вход по коду, по ключу) тоже нечего проверять.
        val scored = items.filter { it.type == ItemType.LOGIN && !it.password.isNullOrEmpty() }

        val staleBefore = now - STALE_DAYS * Item.MILLIS_PER_DAY

        val leaked = scored.filter { item ->
            item.password?.takeIf(String::isNotEmpty)?.let(breachIndex::contains) == true
        }
        val reused = scored.filter { it.password.orEmpty() in reusedPasswords && it.password?.isNotEmpty() == true }
        val weak = scored.filter { it.strengthScore < WEAK_THRESHOLD }
        val stale = scored.filter { it.passwordUpdatedAt < staleBefore }

        val penalty = HealthIssueKind.LEAKED.penalty * leaked.size +
            HealthIssueKind.REUSED.penalty * reused.size +
            HealthIssueKind.WEAK.penalty * weak.size +
            HealthIssueKind.STALE.penalty * stale.size

        val issues = listOf(
            HealthIssue(HealthIssueKind.LEAKED, leaked.map(Item::id)),
            HealthIssue(HealthIssueKind.REUSED, reused.map(Item::id)),
            HealthIssue(HealthIssueKind.WEAK, weak.map(Item::id)),
            HealthIssue(HealthIssueKind.STALE, stale.map(Item::id)),
        ).filter { it.count > 0 }

        val buckets = RiskLevel.entries.map { level ->
            StrengthBucket(level, scored.count { RiskLevel.forScore(it.strengthScore) == level })
        }

        return VaultHealth(
            // Пустое хранилище здорово по умолчанию, а не «требует внимания».
            score = if (scored.isEmpty()) 100 else (100 - penalty).coerceIn(0, 100),
            totalItems = items.size,
            buckets = buckets,
            issues = issues,
            duressAt = duressAt,
        )
    }

    companion object {
        /** Порог «слабого» пароля — тот же, что у [RiskLevel.CRITICAL]. */
        const val WEAK_THRESHOLD = 40

        /** После скольких дней пароль считается устаревшим. */
        const val STALE_DAYS = 180L
    }
}
