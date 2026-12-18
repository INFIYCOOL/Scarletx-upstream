package ai.antigem.ui.run

import ai.antigem.data.ide.QuickCommandStore
import ai.antigem.i18n.L
import ai.antigem.theme.AppColors
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

/** A compact glyph with an independent touch target. Do not fetch Git or open an IME here. */
@Composable
internal fun QuickBolt(enabled: Boolean = true, floating: Boolean = false, open: (favorites: Boolean) -> Unit) {
    val context = LocalContext.current
    val large by QuickCommandStore.largeTargets.collectAsState()
    LaunchedEffect(Unit) {
        if (QuickCommandStore.largeTargets.value == null) {
            try { QuickCommandStore(context.noBackupFilesDir).load() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Opening the menu offers a retry. */ }
        }
    }
    Box(Modifier.size(if (large == true) 60.dp else 48.dp).clip(CircleShape)
        .combinedClickable(enabled = enabled, role = Role.Button, onClick = { open(false) },
            onLongClickLabel = L.quick.favorites, onLongClick = { open(true) }),
        contentAlignment = Alignment.Center) {
        if (floating) {
            Surface(modifier = Modifier.size(if (large == true) 44.dp else 36.dp), shape = CircleShape,
                color = AppColors.editorPanel.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, AppColors.editorText.copy(alpha = 0.22f))) {
                Icon(Icons.Default.Bolt, L.quick.title, Modifier.padding(6.dp), tint = AppColors.editorText)
            }
        } else Icon(Icons.Default.Bolt, L.quick.title, tint = AppColors.editorText)
    }
}
