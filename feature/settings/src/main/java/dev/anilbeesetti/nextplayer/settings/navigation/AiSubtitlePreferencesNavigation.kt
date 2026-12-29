package dev.anilbeesetti.nextplayer.settings.navigation

import androidx.compose.runtime.SideEffect
import androidx.navigation3.runtime.EntryProviderScope
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import dev.anilbeesetti.nextplayer.settings.screens.subtitle.AiSubtitlePreferencesScreen
import dev.anilbeesetti.nextplayer.settings.screens.subtitle.AiSubtitlePreferencesViewModel
import kotlinx.serialization.Serializable
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

@Serializable
object AiSubtitlePreferencesRoute : NavKey

fun NavBackStack<NavKey>.navigateToAiSubtitlePreferences() {
    add(element = AiSubtitlePreferencesRoute)
}

fun EntryProviderScope<NavKey>.aiSubtitlePreferencesEntry(onNavigateUp: () -> Unit) {
    entry<AiSubtitlePreferencesRoute> {
        val output = AiSubtitlePreferencesViewModel.Output(
            navigateUp = onNavigateUp,
        )
        val viewModel = koinViewModel<AiSubtitlePreferencesViewModel>(
            parameters = { parametersOf(output) },
        )
        SideEffect { viewModel.output = output }
        AiSubtitlePreferencesScreen(viewModel = viewModel)
    }
}
