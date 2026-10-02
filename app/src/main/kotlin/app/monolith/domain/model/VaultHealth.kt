package app.monolith.domain.model

/** Уровень риска. Единственное место, где в интерфейсе появляется цвет. */
enum class RiskLevel(val label: String) {
    CRITICAL("Слабый"),
    HIGH("Средний"),
    MEDIUM("Хороший"),
    LOW("Надёжный"),
    ;

    companion object {
        /** Порог берётся по оценке стойкости 0–100. */
        fun forScore(score: Int): RiskLevel = when {
            score < 40 -> CRITICAL
            score < 60 -> HIGH
            score < 80 -> MEDIUM
            else -> LOW
        }
    }
}

/** Столбец диаграммы распределения стойкости. */
data class StrengthBucket(
    val level: RiskLevel,
    val count: Int,
)

/** Вид проблемы, найденной проверкой хранилища. */
enum class HealthIssueKind(
    val title: String,
    val subtitle: String,
    val level: RiskLevel,
    /** Штраф к Health Score за каждую запись с этой проблемой. */
    val penalty: Int,
) {
    LEAKED(
        title = "Найдены в списке утечек",
        subtitle = "Есть в базе из 100 000 самых частых паролей — их подбирают первыми",
        level = RiskLevel.CRITICAL,
        penalty = 5,
    ),
    REUSED(
        title = "Повторяющиеся пароли",
        subtitle = "Утечка одного сервиса откроет и остальные",
        level = RiskLevel.CRITICAL,
        penalty = 4,
    ),
    WEAK(
        title = "Слабые пароли",
        subtitle = "Короткие или предсказуемые — подбираются быстро",
        level = RiskLevel.HIGH,
        penalty = 3,
    ),
    STALE(
        title = "Давно не менялись",
        subtitle = "Пароль не обновлялся больше полугода",
        level = RiskLevel.MEDIUM,
        penalty = 2,
    ),
}

/** Проблема вместе с записями, которых она касается. */
data class HealthIssue(
    val kind: HealthIssueKind,
    val itemIds: List<String>,
) {
    val count: Int get() = itemIds.size
}

/**
 * Здоровье хранилища.
 *
 * Аналитика должна чинить, а не просто рисовать: у каждой проблемы есть
 * список конкретных записей, и кнопка «Исправить» ведёт в редактор
 * с открытым генератором.
 */
data class VaultHealth(
    val score: Int,
    val totalItems: Int,
    val buckets: List<StrengthBucket>,
    val issues: List<HealthIssue>,
    /** Момент последнего входа по тревожному паролю, если он был. */
    val duressAt: Long?,
) {
    val verdict: String
        get() = when {
            score < 50 -> "требует внимания"
            score < 75 -> "есть что починить"
            else -> "в порядке"
        }

    val level: RiskLevel get() = RiskLevel.forScore(score)

    fun issue(kind: HealthIssueKind): HealthIssue? = issues.firstOrNull { it.kind == kind }

    companion object {
        val EMPTY = VaultHealth(
            score = 100,
            totalItems = 0,
            buckets = RiskLevel.entries.map { StrengthBucket(it, 0) },
            issues = emptyList(),
            duressAt = null,
        )
    }
}
