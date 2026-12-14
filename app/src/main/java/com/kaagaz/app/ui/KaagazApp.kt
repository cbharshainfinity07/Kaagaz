package com.kaagaz.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.kaagaz.app.R
import com.kaagaz.app.OcrState
import com.kaagaz.app.SavedDetailState
import com.kaagaz.app.SavedListState
import com.kaagaz.app.ScanViewModel
import com.kaagaz.app.data.DocumentType

private const val HOME = "home"
private const val CAMERA = "camera"
private const val RESULT = "result"
private const val REVIEW = "review"
private const val ACTIONS = "actions"
private const val SAVED = "saved/{id}"
private const val SETTINGS = "settings"
private const val LANGUAGE = "settings/language"
private const val CONTACT = "settings/contact"
private const val PERFORMANCE = "performance"

private val colors = lightColorScheme(
    primary = Color(0xFF173D32),
    onPrimary = Color.White,
    background = Color(0xFFFFFDF5),
    onBackground = Color(0xFF18251E),
    surface = Color(0xFFFFFDF5),
    onSurface = Color(0xFF18251E),
    surfaceVariant = Color(0xFFE8F0E8),
    onSurfaceVariant = Color(0xFF253C31),
    error = Color(0xFF9C2420),
)

private val typography = Typography(
    headlineLarge = TextStyle(fontSize = 36.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold),
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 20.sp, lineHeight = 29.sp),
    labelLarge = TextStyle(fontSize = 21.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
internal fun KaagazApp(viewModel: ScanViewModel) {
    val nav = rememberNavController()
    var setupRequested by rememberSaveable { mutableStateOf(!viewModel.hasModel()) }
    MaterialTheme(colorScheme = colors, typography = typography) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            NavHost(
                navController = nav,
                startDestination = HOME,
                modifier = Modifier.safeDrawingPadding(),
            ) {
                composable(HOME) {
                    var modelAvailable by rememberSaveable { mutableStateOf(viewModel.hasModel()) }
                    var checkedModel by rememberSaveable { mutableStateOf(false) }
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                        modelAvailable = viewModel.hasModel()
                    }
                    if (setupRequested && !modelAvailable) {
                        val skipSetup = {
                            setupRequested = false
                            checkedModel = false
                        }
                        BackHandler(onBack = skipSetup)
                        ModelSetupScreen(
                            missingAfterCheck = checkedModel,
                            onCheck = {
                                modelAvailable = viewModel.hasModel()
                                checkedModel = !modelAvailable
                                if (modelAvailable) setupRequested = false
                            },
                            onContinue = skipSetup,
                        )
                    } else {
                        val saved by viewModel.savedDocuments.collectAsStateWithLifecycle()
                        HomeScreen(
                            onScan = { nav.navigate(CAMERA) { launchSingleTop = true } },
                            onSettings = { if (nav.currentDestination?.route == HOME) nav.navigate(SETTINGS) },
                            onDiagnostics = { if (nav.currentDestination?.route == HOME) nav.navigate(PERFORMANCE) },
                            saved = saved,
                            onSaved = { id -> if (nav.currentDestination?.route == HOME) nav.navigate("saved/$id") },
                        )
                    }
                }
                composable(CAMERA) {
                    val inHindi = LocalConfiguration.current.locales[0].language == "hi"
                    CameraScreen(
                        onBack = {
                            if (nav.currentDestination?.route == CAMERA) nav.popBackStack()
                        },
                        onCaptureStart = viewModel::beginCapture,
                        onCaptured = { file ->
                            if (nav.currentDestination?.route == CAMERA) {
                                viewModel.setPhoto(file, inHindi)
                                nav.navigate(RESULT) { popUpTo(CAMERA) { inclusive = true } }
                            } else {
                                file.delete()
                            }
                        },
                    )
                }
                composable(RESULT) {
                    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
                    val photoName by viewModel.photoName.collectAsStateWithLifecycle()
                    val returnHome: () -> Unit = {
                        if (nav.currentDestination?.route == RESULT) {
                            viewModel.discardPhoto()
                            nav.popBackStack()
                        }
                    }
                    BackHandler(onBack = returnHome)
                    ResultScreen(
                        ocrState = ocrState,
                        hasPhoto = photoName != null,
                        onBack = returnHome,
                        onReview = {
                            if (nav.currentDestination?.route == RESULT) nav.navigate(REVIEW)
                        },
                        onRetake = {
                            if (nav.currentDestination?.route == RESULT) {
                                viewModel.discardPhoto()
                                nav.navigate(CAMERA) { popUpTo(HOME) }
                            }
                        },
                    )
                }
                composable(REVIEW) {
                    val photoName by viewModel.photoName.collectAsStateWithLifecycle()
                    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
                    val document = (ocrState as? OcrState.Ready)?.document
                    val leaveReview: () -> Unit = {
                        if (nav.currentDestination?.route == REVIEW) {
                            if (nav.previousBackStackEntry?.destination?.route != RESULT) viewModel.discardPhoto()
                            nav.popBackStack()
                        }
                    }
                    BackHandler(onBack = leaveReview)
                    ReviewScreen(
                        photoName = photoName,
                        ocrState = ocrState,
                        onBack = leaveReview,
                        onRetake = {
                            if (nav.currentDestination?.route == REVIEW) {
                                viewModel.discardPhoto()
                                nav.navigate(CAMERA) { popUpTo(HOME) }
                            }
                        },
                        onActions = if (document != null && document.type != DocumentType.OTHER) {
                            { if (nav.currentDestination?.route == REVIEW) nav.navigate(ACTIONS) }
                        } else {
                            null
                        },
                    )
                }
                composable(ACTIONS) {
                    val ocrState by viewModel.ocrState.collectAsStateWithLifecycle()
                    val scan = (ocrState as? OcrState.Ready)?.actions
                    val back: () -> Unit = {
                        if (nav.currentDestination?.route == ACTIONS) nav.popBackStack()
                    }
                    if (scan != null) {
                        DocumentActionsScreen(scan, viewModel, back)
                    } else {
                        MessageScreen(R.string.actions_title, back) {
                            StatusText(R.string.action_no_longer_available, isError = false)
                        }
                    }
                }
                composable(SAVED) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    val detail = remember(viewModel, id) { viewModel.savedDocument(id) }
                    val state by detail.collectAsStateWithLifecycle(SavedDetailState.Loading)
                    SavedDetailScreen(state) {
                        if (nav.currentDestination?.route == SAVED) nav.popBackStack()
                    }
                }
                composable(SETTINGS) {
                    SettingsScreen(
                        onBack = { nav.popBackStack() },
                        onLanguage = { if (nav.currentDestination?.route == SETTINGS) nav.navigate(LANGUAGE) },
                        onContact = { if (nav.currentDestination?.route == SETTINGS) nav.navigate(CONTACT) },
                    )
                }
                composable(LANGUAGE) {
                    LanguageSettingsScreen(onBack = { if (nav.currentDestination?.route == LANGUAGE) nav.popBackStack() })
                }
                composable(CONTACT) {
                    TrustedContactSettings(viewModel, onBack = {
                        if (nav.currentDestination?.route == CONTACT) nav.popBackStack()
                    })
                }
                composable(PERFORMANCE) {
                    val metrics by viewModel.metrics.collectAsStateWithLifecycle()
                    var modelAvailable by remember { mutableStateOf(viewModel.hasModel()) }
                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { modelAvailable = viewModel.hasModel() }
                    PerformanceScreen(
                        metrics = metrics,
                        onBack = { if (nav.currentDestination?.route == PERFORMANCE) nav.popBackStack() },
                        onModelSetup = if (modelAvailable) null else {
                            {
                                if (nav.currentDestination?.route == PERFORMANCE) {
                                    setupRequested = true
                                    nav.popBackStack()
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
private fun HomeScreen(
    onScan: () -> Unit,
    onSettings: () -> Unit,
    onDiagnostics: () -> Unit,
    saved: SavedListState,
    onSaved: (String) -> Unit,
) {
    val openDiagnostics by rememberUpdatedState(onDiagnostics)
    val diagnosticLabel = stringResource(R.string.debug_title)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { openDiagnostics() }) }
                    .semantics { onLongClick(label = diagnosticLabel) { openDiagnostics(); true } },
            )
        }
        item {
            Text(
                text = stringResource(R.string.home_heading),
                style = MaterialTheme.typography.headlineLarge,
                modifier = Modifier.semantics { heading() },
            )
        }
        item { Text(stringResource(R.string.home_description), style = MaterialTheme.typography.bodyLarge) }
        item { PrimaryButton(R.string.scan_document, onScan, minimumHeight = 88) }
        item {
            TextButton(onClick = onSettings, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.labelLarge)
            }
        }
        item {
            Text(
                text = stringResource(R.string.saved_documents),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
        }
        when (saved) {
            SavedListState.Loading -> item { StatusText(R.string.saved_loading, isError = false) }
            SavedListState.Unavailable -> item { StatusText(R.string.saved_unavailable, isError = true) }
            is SavedListState.Loaded -> if (saved.items.isEmpty()) {
                item { Text(stringResource(R.string.saved_empty), style = MaterialTheme.typography.bodyLarge) }
            } else {
                items(saved.items, key = { it.id }) { row -> SavedDocumentCard(row) { onSaved(row.id) } }
            }
        }
    }
}

@Composable
internal fun ScreenHeader(title: Int, onBack: () -> Unit) {
    TextButton(
        onClick = onBack,
        modifier = Modifier.heightIn(min = 48.dp),
    ) {
        Text(stringResource(R.string.back), style = MaterialTheme.typography.labelLarge)
    }
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.headlineMedium,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
internal fun MessageScreen(
    title: Int,
    onBack: () -> Unit,
    showBack: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = {
            if (showBack) {
                ScreenHeader(title, onBack)
            } else {
                Text(
                    text = stringResource(title),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() },
                )
            }
            content()
        },
    )
}

@Composable
internal fun PrimaryButton(label: Int, onClick: () -> Unit, enabled: Boolean = true, minimumHeight: Int = 68) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = minimumHeight.dp),
    ) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun PhotoScreenLayout(
    title: Int,
    onBack: () -> Unit,
    media: @Composable (Modifier) -> Unit,
    details: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        if (maxWidth > maxHeight && maxWidth >= 540.dp) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                media(Modifier.weight(1f))
                Column(
                    modifier = Modifier.weight(0.8f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.Start,
                ) {
                    ScreenHeader(title, onBack)
                    details()
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScreenHeader(title, onBack)
                media(Modifier.weight(1f))
                details()
            }
        }
    }
}
