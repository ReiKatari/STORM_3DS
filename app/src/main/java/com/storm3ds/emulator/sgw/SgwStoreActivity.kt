package com.storm3ds.emulator.sgw

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.storm3ds.emulator.ui.theme.AppThemeManager
import com.storm3ds.emulator.ui.theme.MelonTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class SgwStoreActivity : ComponentActivity() {

    private val viewModel: SgwStoreViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        AppThemeManager.applyEdgeToEdgeTheme(this)
        super.onCreate(savedInstanceState)

        val initialFilterName = intent?.getStringExtra(EXTRA_INITIAL_FILTER)
        if (initialFilterName == SgwCatalogFilter.UPDATES.name) {
            viewModel.setFilter(SgwCatalogFilter.UPDATES, fromUser = true)
        }

        setContent {
            MelonTheme {
                val state by viewModel.uiState.collectAsState()
                SgwStoreScreen(
                    state = state,
                    onBack = { finish() },
                    onRefresh = { viewModel.refreshCatalog(forceRefresh = true) },
                    onSearchQueryChanged = { viewModel.setSearchQuery(it) },
                    onFilterChanged = { viewModel.setFilter(it, fromUser = true) },
                    onInstallOrUpdate = { item, choice, replacing ->
                        viewModel.startInstallOrUpdate(item, choice, replacing)
                    },
                    onCancelDownload = { viewModel.cancelActiveDownload() },
                    onDismissStatus = { viewModel.clearStatusMessage() },
                )
            }
        }
    }

    companion object {
        const val EXTRA_INITIAL_FILTER = "extra_sgw_initial_filter"
    }
}
