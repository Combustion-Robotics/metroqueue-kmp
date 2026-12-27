@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.metrolist.shared.ui.vibe

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.back
import com.metrolist.shared.generated.resources.edit
import com.metrolist.shared.generated.resources.vibe_create
import com.metrolist.shared.generated.resources.vibe_edit_named
import com.metrolist.shared.generated.resources.vibes
import com.metrolist.shared.ui.LocalIsTv
import com.metrolist.shared.ui.components.CollapsingTopAppBar
import com.metrolist.shared.ui.components.focusOutline
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.theme.ComponentShapes
import com.metrolist.shared.ui.tv.tvFocusHighlight
import com.metrolist.shared.ui.utils.DragScrollableGrid
import com.metrolist.shared.ui.utils.desktopArrowScroll
import org.jetbrains.compose.resources.stringResource

/** The vibes as animated cards. [onNavigateBack] is null where the app shows navigation of its own, as on desktop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VibesScreen(
    onNavigateBack: (() -> Unit)?,
    onEdit: (id: String?) -> Unit,
    modifier: Modifier = Modifier,
    showTitle: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val isTv = LocalIsTv.current
    val vibes = rememberVibes()
    val gridState = rememberLazyGridState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Column(
        modifier
            .fillMaxSize()
            // Without a composed bar the behavior has no height limit and would swallow upward scrolls.
            .then(
                if (showTitle) {
                    Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)
                } else {
                    Modifier.windowInsetsPadding(WindowInsets.statusBars)
                },
            ),
    ) {
        if (showTitle) {
            CollapsingTopAppBar(
                title = stringResource(Res.string.vibes),
                navigationIcon = { onNavigateBack?.let { VibeBackButton(it) } },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                scrollBehavior = scrollBehavior,
            )
        }
        DragScrollableGrid(
            columns = GridCells.Adaptive(if (isTv) 240.dp else 160.dp),
            state = gridState,
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    top = 8.dp,
                    end = 16.dp,
                    bottom = 16.dp + contentPadding.calculateBottomPadding(),
                ),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize().desktopArrowScroll(gridState),
        ) {
            // The grid only composes the visible cards, so only their scenes run.
            items(vibes, key = { it.id }) { vibe ->
                VibeCard(
                    name = vibe.name,
                    onClick = { VibePlayerState.ask(vibe) },
                    onEdit = { onEdit(vibe.id) },
                ) { focused ->
                    // Only the focused card moves on TV, to keep weaker hardware smooth.
                    VibeScene(vibe.scene, Modifier.fillMaxSize(), animate = !isTv || focused)
                }
            }
            item(key = "create") {
                VibeCard(name = stringResource(Res.string.vibe_create), onClick = { onEdit(null) }) {
                    Box(
                        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            MetrolistIcons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VibeBackButton(onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.tvFocusHighlight(CircleShape),
        shapes = IconButtonDefaults.shapes(),
    ) {
        Icon(MetrolistIcons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(Res.string.back))
    }
}

@Composable
private fun VibeCard(
    name: String,
    onClick: () -> Unit,
    onEdit: (() -> Unit)? = null,
    preview: @Composable (focused: Boolean) -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(if (LocalIsTv.current) 16f / 9f else 3f / 4f)
                .focusOutline(ComponentShapes.CardShape)
                .clip(ComponentShapes.CardShape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = ripple(enableFocusIndication = false),
                    onClickLabel = name,
                    role = Role.Button,
                    onLongClickLabel = onEdit?.let { stringResource(Res.string.edit) },
                    onLongClick = onEdit,
                    onClick = onClick,
                ),
        ) {
            preview(focused)
        }
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            onEdit?.let {
                IconButton(
                    onClick = it,
                    modifier = Modifier.tvFocusHighlight(CircleShape),
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        MetrolistIcons.Outlined.Edit,
                        contentDescription = stringResource(Res.string.vibe_edit_named, name),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
