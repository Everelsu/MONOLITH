package app.monolith.feature.item.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.domain.model.CustomField
import app.monolith.domain.model.ItemType
import app.monolith.ui.components.BannerTone
import app.monolith.ui.components.ButtonVariant
import app.monolith.ui.components.FieldKind
import app.monolith.ui.components.InfoBanner
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoChip
import app.monolith.ui.components.MonoDialog
import app.monolith.ui.components.MonoIconButton
import app.monolith.ui.components.MonoSwitch
import app.monolith.ui.components.MonoTextButton
import app.monolith.ui.components.MonoTextField
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.SectionHeader
import app.monolith.ui.components.SegmentedControl
import app.monolith.ui.components.StrengthMeter
import app.monolith.ui.components.SwitchRow
import app.monolith.ui.components.rememberAutoFocus
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.plural
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/**
 * Создание и правка записи.
 *
 * Набор полей зависит от типа: у логина — сайт, пароль и 2FA, у карты —
 * номер и PIN, у заметки — только текст. Поля, которых у типа нет,
 * не показываются вовсе, а не висят пустыми.
 */
@Composable
fun ItemEditorScreen(
    onClose: () -> Unit,
    onScanQr: () -> Unit,
    scannedOtpAuth: String?,
    onScanConsumed: () -> Unit,
    viewModel: ItemEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val closed by viewModel.closed.collectAsStateWithLifecycle()
    val keyboard = LocalSoftwareKeyboardController.current
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(closed) {
        if (closed) {
            keyboard?.hide()
            onClose()
        }
    }

    LaunchedEffect(scannedOtpAuth) {
        scannedOtpAuth?.let {
            viewModel.applyScannedOtpAuth(it)
            onScanConsumed()
        }
    }

    val requestClose = { if (state.dirty) confirmDiscard = true else onClose() }
    BackHandler(enabled = state.dirty) { confirmDiscard = true }

    if (confirmDiscard) {
        MonoDialog(
            title = "Выйти без сохранения?",
            text = "Изменения в этой записи пропадут.",
            confirmLabel = "Выйти",
            dismissLabel = "Остаться",
            danger = true,
            onConfirm = {
                confirmDiscard = false
                onClose()
            },
            onDismiss = { confirmDiscard = false },
        )
    }

    val draft = state.draft
    val type = draft.type

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MonoColors.Background)
            // imePadding снаружи прокрутки: так уменьшается видимая область,
            // и поле в фокусе прокручивается над клавиатурой. Внутри прокрутки
            // отступ лишь удлинял содержимое, и поле оставалось под клавиатурой.
            .imePadding(),
    ) {
        MonoTopBar(
            title = if (state.isNew) "Новая запись" else "Редактор",
            overline = "Хранилище / ${if (state.isNew) "Создание" else "Правка"}",
            onBack = requestClose,
            actions = {
                MonoTextButton(
                    text = "Сохранить",
                    onClick = viewModel::save,
                    color = if (state.canSave) MonoColors.TextPrimary else MonoColors.TextDisabled,
                )
            },
        )
        if (!state.loaded) return@Column

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.Gutter, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Секции пронумерованы подряд; у заметки нет секции пароля,
            // поэтому номера считаются на месте.
            var section = 0
            if (state.isNew) {
                SectionHeader(title = "Тип записи", index = ++section)
                SegmentedControl(
                    options = ItemType.entries,
                    selected = type,
                    onSelect = viewModel::setType,
                    label = { it.label },
                )
            }

            SectionHeader(title = "Основное", index = ++section)
            val titleFocus = rememberAutoFocus(enabled = state.isNew)
            MonoTextField(
                value = draft.title,
                onValueChange = viewModel::setTitle,
                label = "Название *",
                placeholder = when (type) {
                    ItemType.LOGIN -> "Например, GitHub"
                    ItemType.CARD -> "Например, Зарплатная карта"
                    ItemType.NOTE -> "Например, Wi-Fi дома"
                    ItemType.IDENTITY -> "Например, Паспорт"
                },
                imeAction = ImeAction.Next,
                focusRequester = titleFocus,
                isError = state.titleError,
                supportingText = if (state.titleError) "Без названия запись не найти в списке" else null,
            )

            if (type != ItemType.NOTE) {
                MonoTextField(
                    value = draft.username,
                    onValueChange = viewModel::setUsername,
                    label = type.principalLabel,
                    placeholder = when (type) {
                        ItemType.LOGIN -> "Логин или email"
                        ItemType.CARD -> "0000 0000 0000 0000"
                        else -> ""
                    },
                    kind = when (type) {
                        ItemType.CARD -> FieldKind.Number
                        ItemType.IDENTITY -> FieldKind.Text
                        else -> FieldKind.Plain
                    },
                    imeAction = ImeAction.Next,
                )
            }

            if (type == ItemType.LOGIN) {
                MonoTextField(
                    value = draft.url,
                    onValueChange = viewModel::setUrl,
                    label = "Сайт",
                    placeholder = "example.com",
                    kind = FieldKind.Url,
                    imeAction = ImeAction.Next,
                )
            }

            if (type == ItemType.NOTE) {
                SectionHeader(title = "Текст", index = ++section)
                MonoTextField(
                    value = draft.note,
                    onValueChange = viewModel::setNote,
                    label = "Текст заметки",
                    placeholder = "Хранится зашифрованным",
                    singleLine = false,
                    minLines = 6,
                    imeAction = ImeAction.Default,
                )
            } else {
                SectionHeader(title = type.secretLabel, index = ++section)
                SecretSection(state = state, viewModel = viewModel)
            }

            SectionHeader(title = "Организация", index = ++section)
            OrganizationSection(state = state, viewModel = viewModel)

            SectionHeader(title = "Дополнительно", index = ++section)
            if (type == ItemType.LOGIN) {
                MonoTextField(
                    value = draft.totpSecret,
                    onValueChange = viewModel::setTotpSecret,
                    label = "Код 2FA",
                    placeholder = "Секрет, otpauth:// или steam://",
                    kind = FieldKind.Plain,
                    imeAction = ImeAction.Next,
                    isError = state.totpError,
                    supportingText = if (state.totpError) {
                        "Секрет не похож на настоящий — проверьте или отсканируйте QR-код"
                    } else {
                        "Приложение будет показывать коды 2FA само"
                    },
                    trailing = {
                        MonoIconButton(icon = MonoIcons.Scan, contentDescription = "Сканировать QR-код", onClick = onScanQr)
                    },
                )
            }

            CustomFieldsSection(
                fields = draft.customFields,
                onChange = viewModel::updateCustomField,
                onRemove = viewModel::removeCustomField,
                onAdd = viewModel::addCustomField,
            )

            if (type != ItemType.NOTE) {
                MonoTextField(
                    value = draft.note,
                    onValueChange = viewModel::setNote,
                    label = "Заметка",
                    placeholder = "Ответы на секретные вопросы, подсказки",
                    singleLine = false,
                    minLines = 3,
                    imeAction = ImeAction.Default,
                )
            }

            MonoCard {
                SwitchRow(
                    headline = "Избранное",
                    supporting = "Показывать в начале списка",
                    checked = draft.isFavorite,
                    onCheckedChange = { viewModel.toggleFavorite() },
                )
            }

            MonoButton(
                text = if (state.isNew) "Создать запись" else "Сохранить изменения",
                onClick = viewModel::save,
                enabled = state.canSave,
                loading = state.saving,
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SecretSection(state: EditorUiState, viewModel: ItemEditorViewModel) {
    val type = state.draft.type
    var generatorOpen by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        MonoTextField(
            value = state.draft.password,
            onValueChange = viewModel::setPassword,
            label = type.secretLabel,
            labelTrailing = state.strength?.takeIf { type == ItemType.LOGIN }?.level?.label?.uppercase(),
            labelTrailingColor = MonoColors.forScore(state.strength?.score ?: 0),
            kind = if (type == ItemType.CARD) FieldKind.Number else FieldKind.Secret,
            imeAction = ImeAction.Next,
            trailing = if (type == ItemType.LOGIN) {
                {
                    MonoIconButton(
                        icon = MonoIcons.Refresh,
                        contentDescription = "Сгенерировать пароль",
                        onClick = viewModel::generate,
                        tint = MonoColors.TextPrimary,
                    )
                }
            } else {
                null
            },
        )

        if (type != ItemType.LOGIN) return@Column

        if (state.draft.password.isNotEmpty()) {
            StrengthMeter(score = state.strength?.score ?: 0)
        }

        if (state.generatedNotice) {
            InfoBanner(
                tone = BannerTone.Info,
                title = "Новый пароль подставлен",
                text = "Сохраните запись и поменяйте пароль на самом сайте — иначе войти не получится.",
            )
        }
        if (state.reuseCount > 0) {
            InfoBanner(
                tone = BannerTone.Danger,
                title = "Такой пароль уже используется",
                text = "Он стоит ещё в ${state.reuseCount} ${plural(state.reuseCount, "записи", "записях", "записях")}. " +
                    "Сгенерируйте уникальный — кнопка справа от поля.",
            )
        } else {
            val warnings = state.strength?.notes.orEmpty()
            if (warnings.isNotEmpty() && state.draft.password.isNotEmpty()) {
                InfoBanner(tone = BannerTone.Warning, text = warnings.joinToString(". ") + ".")
            }
        }

        MonoTextButton(
            text = if (generatorOpen) "Свернуть генератор" else "Генератор",
            icon = if (generatorOpen) MonoIcons.ChevronDown else MonoIcons.ChevronRight,
            onClick = { generatorOpen = !generatorOpen },
            color = MonoColors.TextSecondary,
            outlined = true,
        )
        if (generatorOpen) {
            MonoCard(title = "Генератор", trailing = "${state.generatorLength} симв.") {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(text = "ДЛИНА", style = MonoType.Overline, color = MonoColors.TextTertiary, modifier = Modifier.weight(1f))
                        Text(text = state.generatorLength.toString(), style = MonoType.Code, color = MonoColors.TextPrimary)
                    }
                    Slider(
                        value = state.generatorLength.toFloat(),
                        onValueChange = { viewModel.setGeneratorLength(it.toInt()) },
                        valueRange = 8f..64f,
                        colors = SliderDefaults.colors(
                            thumbColor = MonoColors.TextPrimary,
                            activeTrackColor = MonoColors.TextPrimary,
                            inactiveTrackColor = MonoColors.SurfacePressed,
                        ),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Спецсимволы ! # % …",
                            style = MonoType.BodySmall,
                            color = MonoColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        MonoSwitch(checked = state.generatorSymbols, onCheckedChange = viewModel::setGeneratorSymbols)
                    }
                    MonoButton(
                        text = "Сгенерировать и подставить",
                        icon = MonoIcons.Refresh,
                        onClick = viewModel::generate,
                        variant = ButtonVariant.Secondary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun OrganizationSection(state: EditorUiState, viewModel: ItemEditorViewModel) {
    var newTag by rememberSaveable { mutableStateOf("") }
    val addTag = {
        viewModel.addTag(newTag)
        newTag = ""
    }

    MonoCard(title = "Папка") {
    FlowRow(
        modifier = Modifier.padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MonoChip(
            label = "Без папки",
            selected = state.draft.folderId == null,
            onClick = { state.draft.folderId?.let(viewModel::selectFolder) },
        )
        state.folders.forEach { folder ->
            MonoChip(
                label = folder.name,
                selected = state.draft.folderId == folder.id,
                onClick = { viewModel.selectFolder(folder.id) },
            )
        }
    }
    }

    val allTags = (state.availableTags.map { it.name } + state.draft.tagNames).distinctBy(String::lowercase)
    if (allTags.isNotEmpty()) {
        MonoCard(title = "Теги", trailing = state.draft.tagNames.size.toString()) {
            FlowRow(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                allTags.forEach { name ->
                    MonoChip(
                        label = "#$name",
                        mono = true,
                        selected = state.draft.tagNames.any { it.equals(name, ignoreCase = true) },
                        onClick = { viewModel.toggleTag(name) },
                    )
                }
            }
        }
    }
    MonoTextField(
        value = newTag,
        onValueChange = { newTag = it },
        label = "Новый тег",
        placeholder = "например, работа",
        kind = FieldKind.Plain,
        imeAction = ImeAction.Done,
        onImeAction = addTag,
        leadingIcon = MonoIcons.Tag,
        trailing = if (newTag.isNotBlank()) {
            { MonoIconButton(icon = MonoIcons.Plus, contentDescription = "Добавить тег", onClick = addTag, tint = MonoColors.TextPrimary) }
        } else {
            null
        },
    )
}

@Composable
private fun CustomFieldsSection(
    fields: List<CustomField>,
    onChange: (Int, CustomField) -> Unit,
    onRemove: (Int) -> Unit,
    onAdd: () -> Unit,
) {
    fields.forEachIndexed { index, field ->
        MonoCard(title = "Поле ${index + 1}") {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonoTextField(
                        value = field.label,
                        onValueChange = { onChange(index, field.copy(label = it)) },
                        placeholder = "Название поля, например «PIN-код»",
                        imeAction = ImeAction.Next,
                        modifier = Modifier.weight(1f),
                    )
                    MonoIconButton(icon = MonoIcons.Trash, contentDescription = "Удалить поле", onClick = { onRemove(index) })
                }
                MonoTextField(
                    value = field.value,
                    onValueChange = { onChange(index, field.copy(value = it)) },
                    placeholder = "Значение",
                    kind = if (field.secret) FieldKind.Secret else FieldKind.Plain,
                    imeAction = ImeAction.Next,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "СКРЫВАТЬ ЗНАЧЕНИЕ",
                        style = MonoType.Overline,
                        color = MonoColors.TextSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    MonoSwitch(checked = field.secret, onCheckedChange = { onChange(index, field.copy(secret = it)) })
                }
            }
        }
    }
    MonoButton(
        text = "Добавить поле",
        icon = MonoIcons.Plus,
        onClick = onAdd,
        variant = ButtonVariant.Secondary,
        modifier = Modifier.fillMaxWidth(),
    )
}
