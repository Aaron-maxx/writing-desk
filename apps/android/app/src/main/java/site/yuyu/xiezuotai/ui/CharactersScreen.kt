@file:OptIn(ExperimentalMaterial3Api::class)

package site.yuyu.xiezuotai.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import site.yuyu.xiezuotai.AppViewModel
import site.yuyu.xiezuotai.data.characterCardsToJson
import site.yuyu.xiezuotai.data.parseBookCharacters
import site.yuyu.xiezuotai.domain.CharacterCard
import java.util.UUID

/** P1-02：角色卡增删改，保存到 book.characters.<bookId> setting 随书同步。 */
@Composable
fun CharactersScreen(
    vm: AppViewModel,
    messenger: Messenger,
    bookId: String,
    onBack: () -> Unit,
) {
    val books by vm.books.collectAsState()
    val rows by vm.settingRows.collectAsState()
    val book = books.firstOrNull { it.id == bookId && it.deletedAt == null }
    val cards = remember(rows, bookId) { parseBookCharacters(rows, bookId) }
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<CharacterCard?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<CharacterCard?>(null) }

    fun saveCard(card: CharacterCard) {
        val wasEdit = cards.any { it.id == card.id } && editing != null
        val next = if (cards.any { it.id == card.id }) {
            cards.map { if (it.id == card.id) card else it }
        } else {
            cards + card.copy(id = card.id.ifBlank { UUID.randomUUID().toString() })
        }
        scope.launch {
            vm.updateSetting("book.characters.$bookId", characterCardsToJson(next))
            messenger.show(if (wasEdit) "角色卡已更新并同步。" else "角色卡已添加并同步。")
        }
        editing = null
        creating = false
    }

    CharactersContent(
        bookTitle = book?.title ?: "未命名作品",
        cards = cards,
        snackbarHostState = messenger.hostState,
        onBack = { vm.flushEditorAsync(); onBack() },
        onAdd = { creating = true },
        onEdit = { editing = it },
        onDelete = { deleting = it },
    )

    if (creating || editing != null) {
        val initial = editing ?: CharacterCard(id = "", name = "")
        CharacterEditDialog(
            initial = initial,
            isNew = editing == null,
            onDismiss = { creating = false; editing = null },
            onSave = { saveCard(it) },
        )
    }
    deleting?.let { card ->
        ConfirmDialog(
            title = "删除角色卡",
            message = "删除角色「${card.name}」？保存后将从书内角色卡移除。",
            confirmLabel = "删除",
            onDismiss = { deleting = null },
            onConfirm = {
                deleting = null
                scope.launch {
                    vm.updateSetting("book.characters.$bookId", characterCardsToJson(cards.filter { it.id != card.id }))
                    messenger.show("角色卡已删除。")
                }
            },
        )
    }
}

/** 纯展示角色卡列表（截图测试直接渲染）。 */
@Composable
fun CharactersContent(
    bookTitle: String,
    cards: List<CharacterCard>,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (CharacterCard) -> Unit,
    onDelete: (CharacterCard) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("角色卡 · $bookTitle", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("新建角色卡") },
            )
        },
        snackbarHost = { WritingSnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (cards.isEmpty()) {
                item(key = "empty") {
                    Text(
                        "还没有角色卡。记录人物姓名、身份、关系与备注，随书同步到网页端。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            items(cards, key = { it.id.ifBlank { it.name } }) { card ->
                ElevatedCard(Modifier.fillMaxWidth()) {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        leadingContent = {
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            ) {
                                Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.padding(8.dp).size(20.dp))
                            }
                        },
                        headlineContent = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(card.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                if (card.identity.isNotBlank()) {
                                    Text(
                                        card.identity,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        },
                        supportingContent = {
                            Column {
                                if (card.relations.isNotBlank()) Text("关系：${card.relations}", style = MaterialTheme.typography.bodySmall)
                                if (card.note.isNotBlank()) Text("备注：${card.note}", style = MaterialTheme.typography.bodySmall)
                            }
                        },
                        trailingContent = {
                            Row {
                                IconButton(onClick = { onEdit(card) }) {
                                    Icon(Icons.Filled.Edit, contentDescription = "编辑角色卡")
                                }
                                IconButton(onClick = { onDelete(card) }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "删除角色卡", tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun CharacterEditDialog(
    initial: CharacterCard,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (CharacterCard) -> Unit,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var identity by remember(initial.id) { mutableStateOf(initial.identity) }
    var relations by remember(initial.id) { mutableStateOf(initial.relations) }
    var note by remember(initial.id) { mutableStateOf(initial.note) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "新建角色卡" else "编辑角色卡") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it.take(60) }, label = { Text("姓名") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = identity, onValueChange = { identity = it.take(100) }, label = { Text("身份（主角 / 反派 / 师父…）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = relations, onValueChange = { relations = it.take(300) }, label = { Text("关系") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = note, onValueChange = { note = it.take(1000) }, label = { Text("备注") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(initial.copy(name = name.trim(), identity = identity.trim(), relations = relations.trim(), note = note.trim())) },
                enabled = name.isNotBlank(),
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
