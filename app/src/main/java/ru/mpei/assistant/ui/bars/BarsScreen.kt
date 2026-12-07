package ru.mpei.assistant.ui.bars

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import ru.mpei.assistant.ui.common.TopBarFadeScrim
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.mpei.assistant.data.local.SessionStorage
import ru.mpei.assistant.data.repository.AbsenceRepository
import ru.mpei.assistant.data.repository.BarsRepository
import ru.mpei.assistant.ui.absences.AbsencesContent
import ru.mpei.assistant.ui.absences.MpeiRuleDialog
import ru.mpei.assistant.ui.settings.AutostartDialog
import ru.mpei.assistant.ui.theme.AppleSnackbarHost
import ru.mpei.assistant.ui.theme.appleClickable
import ru.mpei.assistant.worker.NotificationDeepLink
import ru.mpei.assistant.worker.NotificationHelper

enum class BarsSubTab(val title: String) {
    GRADES("Оценки"),
    ABSENCES("Пропуски")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarsScreen(
    barsRepository: BarsRepository,
    absenceRepository: AbsenceRepository,
    sessionStorage: SessionStorage,
    deepLinkTarget: NotificationDeepLink? = null,
    onDeepLinkConsumed: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val subjects by remember(barsRepository) {
        barsRepository.getSubjectsFlow()
    }.collectAsState(initial = emptyList())
    var isAuthorized by remember {
        mutableStateOf(barsRepository.isAuthorized())
    }
    var selectedSubTab by rememberSaveable { mutableStateOf(BarsSubTab.GRADES) }
    var isLoading by remember { mutableStateOf(false) }
    var isAbsencesSyncing by remember { mutableStateOf(false) }
    var skipInitialAbsencesSync by remember { mutableStateOf(false) }
    var showLoginDialog by remember { mutableStateOf(false) }
    var showAutostartDialog by remember { mutableStateOf(false) }
    var showRuleInfoDialog by remember { mutableStateOf(false) }

    val gradesListState = rememberLazyListState()
    val absencesListState = rememberLazyListState()

    var highlightedGradeSubject by remember { mutableStateOf<String?>(null) }
    var highlightedMeasureName by remember { mutableStateOf<String?>(null) }
    var autoExpandSubjectName by remember { mutableStateOf<String?>(null) }
    var highlightedAbsenceSubject by remember { mutableStateOf<String?>(null) }

    // Обработка deep-link из уведомлений БАРС (оценки / пропуски)
    LaunchedEffect(deepLinkTarget?.eventId) {
        val target = deepLinkTarget ?: return@LaunchedEffect
        val isAbsencesTarget = target.barsTab == NotificationHelper.BARS_TAB_ABSENCES
        selectedSubTab = if (isAbsencesTarget) BarsSubTab.ABSENCES else BarsSubTab.GRADES

        if (isAbsencesTarget) {
            skipInitialAbsencesSync = true
            highlightedAbsenceSubject = target.subjectName
            onDeepLinkConsumed()
            if (absenceRepository.isAuthorizedInBars()) {
                isAbsencesSyncing = true
                absenceRepository.syncWithBarsAndSchedule()
                isAbsencesSyncing = false
            }
        } else {
            highlightedGradeSubject = target.subjectName
            highlightedMeasureName = target.measureName
            autoExpandSubjectName = target.subjectName
            onDeepLinkConsumed()
            if (barsRepository.isAuthorized()) {
                isAuthorized = true
                isLoading = true
                val res = barsRepository.refreshGrades()
                isLoading = false
                if (res.isFailure) {
                    val msg = res.exceptionOrNull()?.message ?: "Ошибка загрузки"
                    snackbarHostState.showSnackbar(msg)
                    if (msg.contains("Сессия")) {
                        isAuthorized = false
                    }
                }
            }
        }
    }

    // Прокрутка к нужной дисциплине при переходе из уведомления об оценке
    LaunchedEffect(autoExpandSubjectName, subjects, selectedSubTab) {
        val target = autoExpandSubjectName
        if (selectedSubTab == BarsSubTab.GRADES && !target.isNullOrBlank() && subjects.isNotEmpty()) {
            val trimmed = target.trim()
            val idx = subjects.indexOfFirst {
                it.name.trim().equals(trimmed, ignoreCase = true)
            }.let { exact ->
                if (exact >= 0) exact else subjects.indexOfFirst {
                    it.name.trim().contains(trimmed, ignoreCase = true) ||
                        trimmed.contains(it.name.trim(), ignoreCase = true)
                }
            }
            if (idx >= 0) {
                gradesListState.animateScrollToItem(idx)
            }
        }
    }

    // Снятие подсветки через 6 секунд
    LaunchedEffect(highlightedGradeSubject) {
        if (highlightedGradeSubject != null) {
            delay(6000)
            highlightedGradeSubject = null
            highlightedMeasureName = null
        }
    }
    LaunchedEffect(highlightedAbsenceSubject) {
        if (highlightedAbsenceSubject != null) {
            delay(6000)
            highlightedAbsenceSubject = null
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { AppleSnackbarHost(snackbarHostState) }
    ) { _ ->
        val density = LocalDensity.current
        val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        var headerHeightPx by remember { mutableIntStateOf(0) }
        val topOverlayPadding = if (headerHeightPx > 0) {
            with(density) { headerHeightPx.toDp() }
        } else {
            136.dp
        }

        Box(modifier = Modifier.fillMaxSize()) {
            // 1. Нижний слой: контент во всю высоту экрана (плавно уходит под плавающую шапку и переключатель)
            Box(modifier = Modifier.fillMaxSize()) {
                if (selectedSubTab == BarsSubTab.ABSENCES) {
                    AbsencesContent(
                        absenceRepository = absenceRepository,
                        barsRepository = barsRepository,
                        snackbarHostState = snackbarHostState,
                        onShowRuleInfo = { showRuleInfoDialog = true },
                        highlightedSubjectName = highlightedAbsenceSubject,
                        skipInitialSync = skipInitialAbsencesSync,
                        topContentPadding = topOverlayPadding + 4.dp,
                        listState = absencesListState
                    )
                    if (isAbsencesSyncing) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = topOverlayPadding + 8.dp)
                        )
                    }
                } else {
                    when {
                        !isAuthorized -> {
                            // Not authorized state
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = 24.dp,
                                        end = 24.dp,
                                        top = topOverlayPadding,
                                        bottom = 84.dp + navBarBottom
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(bottom = 16.dp)
                                )
                                Text(
                                    text = "Вход в личный кабинет БАРС",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = "Для просмотра КМ и оценок авторизуйтесь через систему МЭИ. Авторизация происходит напрямую на устройстве, данные никуда не отправляются.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    textAlign = TextAlign.Center,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                                Button(
                                    onClick = { showLoginDialog = true }
                                ) {
                                    Text("Войти через БАРС")
                                }
                            }
                        }

                        isLoading && subjects.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = topOverlayPadding, bottom = 84.dp + navBarBottom),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }

                        subjects.isEmpty() -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(
                                        start = 24.dp,
                                        end = 24.dp,
                                        top = topOverlayPadding,
                                        bottom = 84.dp + navBarBottom
                                    ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "Нет загруженных данных",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Button(
                                    onClick = {
                                        scope.launch {
                                            isLoading = true
                                            barsRepository.refreshGrades()
                                            isLoading = false
                                        }
                                    }
                                ) {
                                    Text("Загрузить оценки")
                                }
                            }
                        }

                        else -> {
                            LazyColumn(
                                state = gradesListState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = topOverlayPadding + 4.dp,
                                    bottom = 100.dp + navBarBottom
                                ),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(
                                    items = subjects,
                                    key = { it.id },
                                    contentType = { "subject_card" }
                                ) { subject ->
                                    val isTargetHighlight = !highlightedGradeSubject.isNullOrBlank() && (
                                        subject.name.trim().equals(highlightedGradeSubject!!.trim(), ignoreCase = true) ||
                                            subject.name.trim().contains(highlightedGradeSubject!!.trim(), ignoreCase = true)
                                        )
                                    val shouldAutoExpand = !autoExpandSubjectName.isNullOrBlank() && (
                                        subject.name.trim().equals(autoExpandSubjectName!!.trim(), ignoreCase = true) ||
                                            subject.name.trim().contains(autoExpandSubjectName!!.trim(), ignoreCase = true)
                                        )
                                    SubjectCard(
                                        subject = subject,
                                        isHighlighted = isTargetHighlight,
                                        forceExpand = shouldAutoExpand,
                                        highlightedMeasureName = if (isTargetHighlight) highlightedMeasureName else null,
                                        modifier = Modifier.animateItem()
                                    )
                                }
                            }
                        }
                    }

                    if (isLoading && subjects.isNotEmpty()) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = topOverlayPadding + 8.dp)
                        )
                    }
                }
            }

            // 2. Плавное верхнее затухание под плавающей шапкой и переключателем
            TopBarFadeScrim(
                height = topOverlayPadding + 18.dp,
                modifier = Modifier.align(Alignment.TopCenter)
            )

            // 3. Верхний плавающий блок на полностью прозрачном фоне
            Column(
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
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        ),
                        title = {
                            Column {
                                Text("БАРС")
                                val currentSem = subjects.firstOrNull()?.semester
                                if (!currentSem.isNullOrBlank()) {
                                    Text(
                                        text = currentSem,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        actions = {
                            if (selectedSubTab == BarsSubTab.GRADES) {
                                if (isAuthorized) {
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                isLoading = true
                                                val res = barsRepository.refreshGrades()
                                                isLoading = false
                                                if (res.isFailure) {
                                                    val msg = res.exceptionOrNull()?.message ?: "Ошибка загрузки"
                                                    snackbarHostState.showSnackbar(msg)
                                                    if (msg.contains("Сессия")) {
                                                        isAuthorized = false
                                                    }
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Refresh, contentDescription = "Обновить")
                                    }
                                }
                            } else {
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            isAbsencesSyncing = true
                                            val res = absenceRepository.syncWithBarsAndSchedule()
                                            isAbsencesSyncing = false
                                            if (res.isSuccess) {
                                                snackbarHostState.showSnackbar("Данные о пропусках обновлены из БАРС")
                                            } else {
                                                val msg = res.exceptionOrNull()?.message ?: "Ошибка синхронизации"
                                                snackbarHostState.showSnackbar("Ошибка: $msg")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Синхронизировать с БАРС")
                                }
                                IconButton(onClick = { showRuleInfoDialog = true }) {
                                    Icon(Icons.AutoMirrored.Filled.HelpOutline, contentDescription = "Правило 6,25% МЭИ")
                                }
                            }
                        }
                    )
                }

                // Плавающая капсула переключателя «Оценки» / «Пропуски»
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 3.dp,
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        BarsSubTab.entries.forEach { tab ->
                            val isSelected = selectedSubTab == tab
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else Color.Transparent
                                    )
                                    .appleClickable {
                                        selectedSubTab = tab
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = tab.title,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLoginDialog) {
        BarsLoginWebView(
            onDismiss = { showLoginDialog = false },
            onLoginSuccess = { cookies, studentUrl ->
                isAuthorized = true
                showLoginDialog = false
                if (!sessionStorage.hasShownAutostartPrompt) {
                    sessionStorage.hasShownAutostartPrompt = true
                    showAutostartDialog = true
                }
                scope.launch {
                    barsRepository.onNewLogin(cookies, studentUrl)
                    isLoading = true
                    val res = barsRepository.refreshGrades()
                    isLoading = false
                    if (res.isFailure) {
                        val msg = res.exceptionOrNull()?.message ?: "Ошибка загрузки оценок"
                        snackbarHostState.showSnackbar(msg)
                    } else {
                        snackbarHostState.showSnackbar("Оценки БАРС успешно загружены!")
                    }
                }
            }
        )
    }

    if (showAutostartDialog) {
        AutostartDialog(
            onDismiss = { showAutostartDialog = false }
        )
    }

    if (showRuleInfoDialog) {
        MpeiRuleDialog(onDismiss = { showRuleInfoDialog = false })
    }
}
