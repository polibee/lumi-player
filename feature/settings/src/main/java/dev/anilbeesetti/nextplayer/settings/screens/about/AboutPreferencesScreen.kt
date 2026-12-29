package dev.anilbeesetti.nextplayer.settings.screens.about

import android.content.ClipData
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.anilbeesetti.nextplayer.core.common.extensions.appIcon
import dev.anilbeesetti.nextplayer.core.ui.R
import dev.anilbeesetti.nextplayer.core.ui.components.AppleBadgeTone
import dev.anilbeesetti.nextplayer.core.ui.components.AppleCard
import dev.anilbeesetti.nextplayer.core.ui.components.AppleGroupedRow
import dev.anilbeesetti.nextplayer.core.ui.components.AppleInsetGroupedSection
import dev.anilbeesetti.nextplayer.core.ui.components.ApplePillBadge
import dev.anilbeesetti.nextplayer.core.ui.components.NextTopAppBar
import dev.anilbeesetti.nextplayer.core.ui.components.rememberTvListFocusRequester
import dev.anilbeesetti.nextplayer.core.ui.components.tvFocusDown
import dev.anilbeesetti.nextplayer.core.ui.components.tvListFocus
import dev.anilbeesetti.nextplayer.core.ui.designsystem.NextIcons
import dev.anilbeesetti.nextplayer.core.ui.theme.AppleTheme
import kotlinx.coroutines.launch

private const val REPO_GITHUB_URL = "https://github.com/polibee/lumi-player"
private const val REPO_MAINTAINER = "polibee"
private const val UPSTREAM_GITHUB_URL = "https://github.com/anilbeesetti/nextplayer"
private const val GPLV3_LICENSE_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

@Composable
fun AboutPreferencesScreen(viewModel: AboutPreferencesViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    AboutPreferencesScreenContent(
        state = state,
        onAction = viewModel::onAction,
    )
}

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
)
@Composable
private fun AboutPreferencesScreenContent(
    state: AboutPreferencesUiState,
    onAction: (AboutPreferencesAction) -> Unit,
) {
    val appleColors = AppleTheme.colors
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val appIcon = remember { context.appIcon()?.asImageBitmap() }
    val listFocusRequester = rememberTvListFocusRequester()

    Scaffold(
        topBar = {
            NextTopAppBar(
                title = stringResource(id = R.string.about_name),
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = { onAction(AboutPreferencesAction.NavigateUp) },
                        modifier = Modifier.tvFocusDown(target = listFocusRequester),
                    ) {
                        Icon(
                            imageVector = NextIcons.ArrowBack,
                            contentDescription = stringResource(id = R.string.navigate_up),
                        )
                    }
                },
            )
        },
        containerColor = appleColors.bg,
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(state = rememberScrollState())
                .tvListFocus(focusRequester = listFocusRequester)
                .padding(paddingValues = innerPadding)
                .padding(horizontal = 16.dp)
                .padding(
                    top = 12.dp,
                    bottom = 28.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Apple HIG minimalist Hero brand card
            AppleCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    horizontal = 20.dp,
                    vertical = 24.dp,
                ),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    appIcon?.let {
                        Image(
                            bitmap = it,
                            contentDescription = stringResource(id = R.string.app_name),
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(18.dp)),
                        )
                    }
                    Text(
                        text = stringResource(id = R.string.app_name),
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = appleColors.label,
                        textAlign = TextAlign.Center,
                    )
                    ApplePillBadge(
                        text = "v${state.appVersion}",
                        tone = AppleBadgeTone.Blue,
                    )
                    Text(
                        text = stringResource(id = R.string.about_tagline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = appleColors.secondaryLabel,
                        textAlign = TextAlign.Center,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ApplePillBadge(
                            text = "Media3",
                            tone = AppleBadgeTone.Neutral,
                        )
                        ApplePillBadge(
                            text = "AI Subtitles",
                            tone = AppleBadgeTone.Teal,
                        )
                        ApplePillBadge(
                            text = "LAN Cast",
                            tone = AppleBadgeTone.Purple,
                        )
                        ApplePillBadge(
                            text = "GPLv3",
                            tone = AppleBadgeTone.Green,
                        )
                    }
                }
            }

            // App info & repository section
            AppleInsetGroupedSection(
                header = stringResource(id = R.string.about_section_info),
            ) {
                AppleGroupedRow(
                    title = stringResource(id = R.string.about_repo_title),
                    subtitle = stringResource(id = R.string.about_repo_desc),
                    icon = NextIcons.Cloud,
                    iconTint = appleColors.blue,
                    iconBackground = appleColors.blueTint,
                    showChevron = true,
                    showDivider = true,
                    onClick = {
                        uriHandler.openUriOrShowToast(
                            uri = REPO_GITHUB_URL,
                            context = context,
                        )
                    },
                )
                AppleGroupedRow(
                    title = stringResource(id = R.string.about_author_label),
                    trailingValue = REPO_MAINTAINER,
                    icon = NextIcons.Info,
                    iconTint = appleColors.teal,
                    iconBackground = appleColors.tealTint,
                    showChevron = false,
                    showDivider = true,
                )
                AppleGroupedRow(
                    title = stringResource(id = R.string.about_version_label),
                    trailingValue = state.appVersion,
                    icon = NextIcons.Info,
                    iconTint = appleColors.blue,
                    iconBackground = appleColors.blueTint,
                    showChevron = false,
                    showDivider = true,
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(
                                clipEntry = ClipEntry(
                                    ClipData.newPlainText(
                                        "version",
                                        state.appVersion,
                                    ),
                                ),
                            )
                            Toast.makeText(
                                context,
                                context.getString(R.string.about_version_copied),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
                AppleGroupedRow(
                    title = stringResource(id = R.string.about_license_label),
                    subtitle = stringResource(id = R.string.about_license_value),
                    icon = NextIcons.CheckBox,
                    iconTint = appleColors.green,
                    iconBackground = appleColors.greenTint,
                    showChevron = true,
                    showDivider = true,
                    onClick = {
                        uriHandler.openUriOrShowToast(
                            uri = GPLV3_LICENSE_URL,
                            context = context,
                        )
                    },
                )
                AppleGroupedRow(
                    title = stringResource(id = R.string.libraries),
                    subtitle = stringResource(id = R.string.about_libraries_desc),
                    icon = NextIcons.Style,
                    iconTint = appleColors.purple,
                    iconBackground = appleColors.purpleTint,
                    showChevron = true,
                    showDivider = true,
                    onClick = { onAction(AboutPreferencesAction.OpenLibraries) },
                )
                AppleGroupedRow(
                    title = stringResource(id = R.string.about_privacy_label),
                    subtitle = stringResource(id = R.string.about_privacy_desc),
                    icon = NextIcons.Lock,
                    iconTint = appleColors.teal,
                    iconBackground = appleColors.tealTint,
                    showChevron = false,
                    showDivider = false,
                )
            }

            // Upstream GPLv3 attribution
            AppleInsetGroupedSection(
                header = stringResource(id = R.string.about_section_attribution),
            ) {
                AppleGroupedRow(
                    title = stringResource(id = R.string.about_upstream_title),
                    subtitle = stringResource(id = R.string.about_upstream_desc),
                    icon = NextIcons.Link,
                    iconTint = appleColors.orange,
                    iconBackground = appleColors.orangeTint,
                    showChevron = true,
                    showDivider = false,
                    onClick = {
                        uriHandler.openUriOrShowToast(
                            uri = UPSTREAM_GITHUB_URL,
                            context = context,
                        )
                    },
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

internal fun UriHandler.openUriOrShowToast(uri: String, context: Context) {
    try {
        openUri(uri = uri)
    } catch (e: Exception) {
        Toast.makeText(
            context,
            context.getString(R.string.error_opening_link),
            Toast.LENGTH_SHORT,
        ).show()
    }
}
