package ru.mpei.assistant.ui.headman

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import ru.mpei.assistant.ui.common.TopBarFadeScrim
import ru.mpei.assistant.ui.theme.AppleTopMenuShape
import ru.mpei.assistant.data.model.headman.*
import ru.mpei.assistant.data.parser.HeadmanParser
import ru.mpei.assistant.data.repository.HeadmanRepository

@Composable
fun HeadmanScreen(repository: HeadmanRepository) {
    val group by repository.group.collectAsState()
    var tab by rememberSaveable(group?.id) { mutableIntStateOf(0) }
    var journals by remember { mutableStateOf<List<HeadmanJournal>>(emptyList()) }
    var journal by remember { mutableStateOf<HeadmanJournal?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(group?.id, retry) {
        loading = true; error = null
        val result = repository.journals()
        loading = false
        if (result.isSuccess) {
            journals = result.getOrThrow()
            journal = HeadmanParser.currentJournal(journals)
            if (journal == null) error = if (journals.isEmpty()) "Для группы пока нет учебных журналов"
                else "Журнал текущего семестра не найден. Выберите семестр вручную"
        } else error = result.exceptionOrNull()?.message ?: "Не удалось загрузить журналы"
    }

    val density = LocalDensity.current
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val topOverlayPadding = if (headerHeightPx > 0) {
        with(density) { headerHeightPx.toDp() }
    } else {
        96.dp
    }

    @Composable
    fun journalHeaderBlock() {
        val groupLabel = group?.name.orEmpty()
        if (groupLabel.isNotBlank()) {
            Text(
                groupLabel,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (journals.isNotEmpty()) {
            HeadmanChoice("Семестр", journal?.name ?: "Выберите семестр", journals.map { it.name }) { index ->
                journal = journals[index]; error = null
            }
        }
        error?.let { message ->
            HeadmanError(message) { retry++ }
        }
    }

    Box(Modifier.fillMaxSize()) {
        // 1. Нижний слой: контент во всю высоту экрана (плавно уходит под плавающие вкладки)
        when (tab) {
            1 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topOverlayPadding)
                ) {
                    Text(
                        group?.name.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                    HeadmanRoster(repository)
                }
            }
            0 -> {
                val selected = journal
                if (selected != null) {
                    key(selected.id) {
                        HeadmanAttendance(
                            repository = repository,
                            journal = selected,
                            topContentPadding = topOverlayPadding,
                            headerContent = { journalHeaderBlock() }
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = topOverlayPadding + 4.dp,
                            bottom = 100.dp + navBarBottom
                        )
                    ) {
                        item(key = "journal_header") {
                            journalHeaderBlock()
                        }
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = topOverlayPadding)
                ) {
                    journalHeaderBlock()
                    journal?.let { selected ->
                        key(selected.id) {
                            HeadmanReports(repository, selected)
                        }
                    }
                }
            }
        }

        // 2. Плавное верхнее затухание под плавающей панелью вкладок
        TopBarFadeScrim(
            height = topOverlayPadding + 18.dp,
            modifier = Modifier.align(Alignment.TopCenter)
        )

        // 3. Верхняя плавающая панель вкладок на прозрачном фоне
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color.Transparent)
                .onSizeChanged { size ->
                    headerHeightPx = size.height
                }
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 4.dp,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                TabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
                    listOf("Посещаемость", "Список группы", "Отчёты").forEachIndexed { index, title ->
                        Tab(selected = tab == index, onClick = { tab = index }, modifier = Modifier.height(44.dp),
                            text = { Text(title, maxLines = 1, style = MaterialTheme.typography.labelSmall) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun HeadmanChoice(label: String, selected: String, options: List<String>, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: $selected")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, text ->
                DropdownMenuItem(text = { Text(text) }, onClick = { expanded = false; onSelect(index) })
            }
        }
    }
}

@Composable
internal fun HeadmanError(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = onRetry) { Text("Повторить") }
    }
}
