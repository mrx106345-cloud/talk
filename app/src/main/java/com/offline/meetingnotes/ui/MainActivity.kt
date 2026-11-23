package com.offline.meetingnotes.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.offline.meetingnotes.MeetingNotesApp
import com.offline.meetingnotes.core.AppContainer
import com.offline.meetingnotes.ui.theme.MeetingNotesTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as MeetingNotesApp).container

        setContent {
            MeetingNotesTheme {
                AppRoot(container)
            }
        }
    }
}

@Composable
private fun AppRoot(container: AppContainer) {
    val viewModel: MainViewModel = viewModel(
        factory = viewModelFactory { initializer { MainViewModel(container) } },
    )
    val context = LocalContext.current

    val state by viewModel.recording.collectAsStateWithLifecycle()
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val detail by viewModel.openSession.collectAsStateWithLifecycle()
    val searchMatches by viewModel.searchMatches.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            val open = detail
            if (open == null) {
                MainScreen(
                    state = state,
                    sessions = sessions,
                    onStart = { viewModel.start(context) },
                    onStop = { viewModel.stop(context) },
                    onOpenSession = viewModel::open,
                    onDeleteAllAudio = viewModel::deleteAllSessionAudio,
                    onDismissError = viewModel::dismissError,
                    onTogglePause = viewModel::togglePause,
                    searchMatches = searchMatches,
                    onSearchChange = viewModel::onSearchChange,
                )
            } else {
                SessionDetailScreen(
                    detail = open,
                    onBack = viewModel::close,
                    onRename = viewModel::renameSpeaker,
                    onRenameSession = viewModel::renameSession,
                    onDelete = viewModel::deleteSession,
                    onCopy = viewModel::transcriptText,
                    onUpdateSegment = viewModel::updateSegmentText,
                    onExport = viewModel::export,
                )
            }
        }
    }
}
