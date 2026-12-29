package dev.anilbeesetti.nextplayer.settings.navigation

import androidx.compose.runtime.SideEffect
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import dev.anilbeesetti.nextplayer.settings.screens.metadata.MetadataPreferencesScreen
import dev.anilbeesetti.nextplayer.settings.screens.metadata.MetadataPreferencesViewModel
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Serializable
object MetadataPreferencesRoute : NavKey

fun NavBackStack<NavKey>.navigateToMetadataPreferences() {
    add(element = MetadataPreferencesRoute)
}

fun EntryProviderScope<NavKey>.metadataPreferencesEntry(onNavigateUp: () -> Unit) {
    entry<MetadataPreferencesRoute> {
        val output = MetadataPreferencesViewModel.Output(
            navigateUp = onNavigateUp,
        )
        val viewModel = koinViewModel<MetadataPreferencesViewModel>(
            parameters = { parametersOf(output) },
        )
        SideEffect { viewModel.output = output }
        MetadataPreferencesScreen(viewModel = viewModel)
    }
}
