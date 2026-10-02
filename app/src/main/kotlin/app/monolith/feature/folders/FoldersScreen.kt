package app.monolith.feature.folders

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.monolith.domain.model.FolderNode
import app.monolith.ui.components.AsciiArt
import app.monolith.ui.components.EmptyState
import app.monolith.ui.components.ListRow
import app.monolith.ui.components.MonoButton
import app.monolith.ui.components.MonoCard
import app.monolith.ui.components.MonoDialog
import app.monolith.ui.components.MonoIconButton
import app.monolith.ui.components.MonoTextField
import app.monolith.ui.components.MonoTopBar
import app.monolith.ui.components.rememberAutoFocus
import app.monolith.ui.icons.MonoIcons
import app.monolith.ui.plural
import app.monolith.ui.theme.Dimens
import app.monolith.ui.theme.MonoColors
import app.monolith.ui.theme.MonoType

/** Папки: создать, переименовать, вложить, удалить. */
@Composable
fun FoldersScreen(
    onBack: () -> Unit,
    viewModel: FoldersViewModel = hiltViewModel(),
) {
    val tree by viewModel.tree.collectAsStateWithLifecycle()
    val dialog by viewModel.dialog.collectAsStateWithLifecycle()

    dialog?.let { current ->
        when (current) {
            is FolderDialog.Create -> NameDialog(
                title = current.parent?.let { "Папка внутри «${it.name}»" } ?: "Новая папка",
                initial = "",
                confirmLabel = "Создать",
                onConfirm = { viewModel.create(it, current.parent) },
                onDismiss = viewModel::dismiss,
            )

            is FolderDialog.Rename -> NameDialog(
                title = "Переименовать папку",
                initial = current.folder.name,
                confirmLabel = "Сохранить",
                onConfirm = { viewModel.rename(current.folder, it) },
                onDismiss = viewModel::dismiss,
            )

            is FolderDialog.Delete -> MonoDialog(
                title = "Удалить папку «${current.folder.name}»?",
                text = "Записи не пропадут — они переедут в «Без папки». Вложенные папки удалятся вместе с этой.",
                confirmLabel = "Удалить",
                danger = true,
                onConfirm = { viewModel.delete(current.folder) },
                onDismiss = viewModel::dismiss,
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MonoColors.Background)) {
        MonoTopBar(
            title = "Папки",
            overline = "Настройки / Папки",
            onBack = onBack,
            actions = {
                MonoIconButton(
                    icon = MonoIcons.Plus,
                    contentDescription = "Новая папка",
                    onClick = { viewModel.open(FolderDialog.Create(null)) },
                    tint = MonoColors.TextPrimary,
                )
            },
        )
        val nodes = tree ?: return@Column
        if (nodes.isEmpty()) {
            EmptyState(
                title = "Папок пока нет",
                subtitle = "Папки помогают разложить записи: «Работа», «Банки», «Соцсети».",
                art = AsciiArt.FOLDERS,
                action = {
                    MonoButton(
                        text = "Создать папку",
                        icon = MonoIcons.Plus,
                        onClick = { viewModel.open(FolderDialog.Create(null)) },
                        fillWidth = false,
                    )
                },
            )
            return@Column
        }

        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.Gutter, vertical = 8.dp),
        ) {
            MonoCard {
                nodes.forEachIndexed { index, node ->
                    FolderRow(
                        node = node,
                        showDivider = index != nodes.lastIndex,
                        onAddChild = { viewModel.open(FolderDialog.Create(node.folder)) },
                        onRename = { viewModel.open(FolderDialog.Rename(node.folder)) },
                        onDelete = { viewModel.open(FolderDialog.Delete(node.folder)) },
                    )
                }
            }
            Text(
                text = "Удаление папки не удаляет записи — они переезжают в «Без папки».",
                style = MonoType.Caption,
                color = MonoColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun FolderRow(
    node: FolderNode,
    showDivider: Boolean,
    onAddChild: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    ListRow(
        headline = node.folder.name,
        supporting = "${node.itemCount} ${plural(node.itemCount, "запись", "записи", "записей")}",
        leading = {
            Spacer(modifier = Modifier.width((node.depth * 20).dp))
            androidx.compose.material3.Icon(
                imageVector = MonoIcons.Folder,
                contentDescription = null,
                tint = MonoColors.TextSecondary,
            )
        },
        trailing = {
            Box {
                MonoIconButton(icon = MonoIcons.More, contentDescription = "Действия с папкой", onClick = { menuOpen = true })
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = MonoColors.SurfaceRaised,
                    shape = Dimens.Shape,
                ) {
                    MenuItem("Папка внутри") { menuOpen = false; onAddChild() }
                    MenuItem("Переименовать") { menuOpen = false; onRename() }
                    MenuItem("Удалить", danger = true) { menuOpen = false; onDelete() }
                }
            }
        },
        showDivider = showDivider,
    )
}

@Composable
private fun MenuItem(text: String, danger: Boolean = false, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text = text, style = MonoType.Body, color = if (danger) MonoColors.Critical else MonoColors.TextPrimary) },
        onClick = onClick,
    )
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    val focus = rememberAutoFocus()
    val submit = { if (name.isNotBlank()) onConfirm(name) }

    MonoDialog(
        title = title,
        confirmLabel = confirmLabel,
        confirmEnabled = name.isNotBlank(),
        onConfirm = submit,
        onDismiss = onDismiss,
    ) {
        MonoTextField(
            value = name,
            onValueChange = { name = it },
            placeholder = "Название папки",
            imeAction = ImeAction.Done,
            onImeAction = submit,
            focusRequester = focus,
        )
    }
}
