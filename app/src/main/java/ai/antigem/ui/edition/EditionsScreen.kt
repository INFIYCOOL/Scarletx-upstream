package ai.antigem.ui.edition

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.antigem.data.edition.Edition
import ai.antigem.data.edition.EditionSkills
import ai.antigem.data.edition.EditionStatus
import ai.antigem.data.edition.Editions
import ai.antigem.theme.QuotaGreen
import ai.antigem.ui.cloud.CloudDesktopActivity
import ai.antigem.ui.components.bouncyVerticalScroll
import kotlinx.coroutines.launch

/** Settings → Editions: what each of the combined repositories brought into this app. */
@Composable
fun EditionsScreen(cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxSize()
            .bouncyVerticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = cardBg),
            border = cardBorder,
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .background(ai.antigem.theme.AppColors.accentTeal.copy(alpha = 0.14f), RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Outlined.Layers,
                            null,
                            tint = ai.antigem.theme.AppColors.accentTeal,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Editions", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        Text(
                            "${Editions.all.size} repositories combined · ${Editions.mergedCount} fully merged",
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
                        )
                    }
                }
                Text(
                    "This app is one build of five AntiGem editions. Features that live in their own " +
                        "files were ported; features that replace the chat or file screens are listed " +
                        "with the reason they could not be.",
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f)
                )
            }
        }

        Button(
            onClick = { context.startActivity(Intent(context, CloudDesktopActivity::class.java)) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Icon(Icons.Outlined.DesktopWindows, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Open Cloud Desktop (Kirino)")
        }

        SkillsCard(cardBg, cardBorder)

        Editions.all.forEach { edition ->
            EditionCard(edition, cardBg, cardBorder)
        }
    }
}

/** Installs the Aura skills into every agent's own skills folder, through the IDE bridge. */
@Composable
private fun SkillsCard(cardBg: Color, cardBorder: BorderStroke) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = cardBorder,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Aura skills", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Text(
                "Gravitas and last30days ship inside the app. Install them once and every agent " +
                    "(AGY, Claude Code, OpenCode, Codex, DeepSeek Harness) reads them from its own " +
                    "skills folder.",
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
            )
            EditionSkills.ALL.forEach { skill ->
                Row(verticalAlignment = Alignment.Top) {
                    Text("·", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${skill.name}: ${skill.description}",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    if (busy) return@OutlinedButton
                    busy = true
                    scope.launch {
                        val result = EditionSkills.installAll(context)
                        busy = false
                        Toast.makeText(
                            context,
                            result.fold({ it }, { "Skills not installed: ${it.message}" }),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (busy) "Installing…" else "Install for every agent")
            }
        }
    }
}

@Composable
private fun EditionCard(edition: Edition, cardBg: Color, cardBorder: BorderStroke) {
    Card(
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = cardBorder,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(edition.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(
                        edition.repo,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusChip(edition.status)
            }

            Text(
                edition.basedOn,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
            Text(
                edition.summary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
            )

            HorizontalDivider(thickness = 0.6.dp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))

            edition.brings.forEach { line ->
                Row(verticalAlignment = Alignment.Top) {
                    Text("·", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        line,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                    )
                }
            }

            edition.note?.let { note ->
                Spacer(Modifier.height(2.dp))
                Text(
                    note,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }
    }
}

@Composable
private fun StatusChip(status: EditionStatus) {
    val (label, color) = when (status) {
        EditionStatus.MERGED -> "Merged" to QuotaGreen
        EditionStatus.PARTIAL -> "Partly merged" to MaterialTheme.colorScheme.tertiary
        EditionStatus.SUPERSEDED -> "In base" to MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
    }
    Box(
        Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(label, fontSize = 10.sp, fontWeight = FontWeight.Medium, color = color)
    }
}
