package app.monolith.domain.model

/**
 * Папка. Вложенность — через [parentId], ссылку на саму же таблицу.
 *
 * Удаление папки не удаляет записи: внешний ключ на `item` объявлен как
 * `ON DELETE SET NULL`, и записи уезжают в «Без папки». Каскад оставлен там,
 * где потеря дочерних данных ожидаема (история паролей, связи с тегами),
 * а для папок выбран SET NULL — пароль ценнее группировки.
 */
data class Folder(
    val id: String,
    val vaultId: Long,
    val parentId: String?,
    val name: String,
    val sortOrder: Int,
)

/** Папка вместе с уровнем вложенности и числом записей — для экрана «Папки». */
data class FolderNode(
    val folder: Folder,
    val depth: Int,
    val itemCount: Int,
) {
}

/** Псевдопапка для записей без folder_id. Не хранится в базе. */
object UnfiledFolder {
    const val NAME = "Без папки"
}
