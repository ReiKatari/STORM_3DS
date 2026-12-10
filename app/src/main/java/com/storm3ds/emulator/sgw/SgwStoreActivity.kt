package com.storm3ds.emulator.sgw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.storm3ds.emulator.extensions.applyImmersiveFullscreen
import com.storm3ds.emulator.ui.theme.AppThemeManager
import com.storm3ds.emulator.ui.theme.MelonTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class SgwStoreActivity : ComponentActivity() {

    private val viewModel: SgwStoreViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        AppThemeManager.applyEdgeToEdgeTheme(this)
        super.onCreate(savedInstanceState)
        window.applyImmersiveFullscreen()

        val initialFilterName = intent?.getStringExtra(EXTRA_INITIAL_FILTER)
        val initialFilter = SgwCatalogFilter.entries.firstOrNull { it.name == initialFilterName }
        if (initialFilter != null) {
            viewModel.setFilter(initialFilter, fromUser = true)
        }
        val highlightUri = intent?.getStringExtra(EXTRA_HIGHLIGHT_ROM_URI)
        if (!highlightUri.isNullOrBlank()) {
            viewModel.setHighlightedRomUri(highlightUri)
        }

        setContent {
            MelonTheme {
                BackHandler { finish() }
                val state by viewModel.uiState.collectAsState()
                val boxArtIndexReady by viewModel.boxArtIndexReady.collectAsState()
                SgwStoreScreen(
                    state = state,
                    boxArtIndexReady = boxArtIndexReady,
                    imageHttpClient = viewModel.imageHttpClient,
                    resolveCoverCandidates = viewModel::resolveCoverCandidates,
                    onBack = { finish() },
                    onRefresh = { viewModel.refreshCatalog(forceRefresh = true) },
                    onSearchQueryChanged = { viewModel.setSearchQuery(it) },
                    onFilterChanged = { viewModel.setFilter(it, fromUser = true) },
                    onQuickFilterChanged = { viewModel.selectQuickFilter(it) },
                    onDownloadEntry = { viewModel.downloadEntry(it) },
                    onUpdateRom = { viewModel.updateRom(it) },
                    onCancelDownload = { viewModel.cancelActiveDownload() },
                    onDismissStatus = { viewModel.clearStatusMessage() },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        window.applyImmersiveFullscreen()
        viewModel.onResume()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.applyImmersiveFullscreen()
        }
    }

    companion object {
        const val EXTRA_INITIAL_FILTER = "extra_sgw_initial_filter"
        const val EXTRA_HIGHLIGHT_ROM_URI = "extra_sgw_highlight_rom_uri"
    }
}
