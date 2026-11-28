package com.pumppan.controlx2.help

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jwoglom.controlx2.R
import com.jwoglom.controlx2.presentation.theme.ControlX2Theme
import com.pumppan.controlx2.PumppanLocale

/** 从应用内各入口打开大剂量说明；[section] 预留章节锚点，本轮只传值不做跳转。 */
object BolusHelpLauncher {
    const val SECTION_BOLUS = "bolus"
    const val SECTION_WIZARD = "wizard"
    const val SECTION_PRESETS = "presets"
    const val SECTION_SCHEDULED = "scheduled"
    const val SECTION_SETTINGS = "settings"

    fun open(context: Context, section: String? = null) {
        val intent = Intent(context, BolusHelpActivity::class.java)
        section?.let { intent.putExtra(BolusHelpActivity.EXTRA_SECTION, it) }
        context.startActivity(intent)
    }
}

class BolusHelpActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SECTION = "section"
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(PumppanLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val section = intent?.getStringExtra(EXTRA_SECTION)
        setContent {
            ControlX2Theme {
                BolusHelpScreen(section = section, onExit = ::finish)
            }
        }
    }
}

private const val MIN_FONT_SCALE = 0.8f
private const val MAX_FONT_SCALE = 1.8f
private const val FONT_SCALE_STEP = 0.1f

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BolusHelpScreen(section: String?, onExit: () -> Unit) {
    val context = LocalContext.current
    val asset = remember { BolusHelpMarkdown.assetForLocale(context) }
    val blocks = remember(asset) {
        runCatching { BolusHelpMarkdown.parse(BolusHelpMarkdown.load(context, asset)) }
            .getOrDefault(emptyList())
    }
    var fontScale by rememberSaveable { mutableFloatStateOf(1f) }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    IconButton(onClick = onExit) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.help_exit),
                        )
                    }
                    Text(
                        text = stringResource(R.string.help_bolus_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                Row {
                    IconButton(
                        onClick = {
                            fontScale = (fontScale - FONT_SCALE_STEP)
                                .coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
                        },
                    ) {
                        Icon(
                            Icons.Filled.ZoomOut,
                            contentDescription = stringResource(R.string.help_zoom_out),
                        )
                    }
                    IconButton(
                        onClick = {
                            fontScale = (fontScale + FONT_SCALE_STEP)
                                .coerceIn(MIN_FONT_SCALE, MAX_FONT_SCALE)
                        },
                    ) {
                        Icon(
                            Icons.Filled.ZoomIn,
                            contentDescription = stringResource(R.string.help_zoom_in),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            blocks.forEach { block -> HelpBlockText(block, fontScale) }
        }
    }
}

@Composable
private fun HelpBlockText(block: BolusHelpBlock, fontScale: Float) {
    when (block) {
        is BolusHelpBlock.Title -> Text(
            text = block.text,
            fontSize = 24.sp * fontScale,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 12.dp),
        )

        is BolusHelpBlock.Heading -> Text(
            text = block.text,
            fontSize = 19.sp * fontScale,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
        )

        is BolusHelpBlock.Quote -> Text(
            text = block.text,
            fontSize = 14.sp * fontScale,
            lineHeight = 20.sp * fontScale,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
        )

        is BolusHelpBlock.Bullet -> Row(
            modifier = Modifier.padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = if (block.ordered) "1." else "•",
                fontSize = 14.sp * fontScale,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = block.text,
                fontSize = 14.sp * fontScale,
                lineHeight = 20.sp * fontScale,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        is BolusHelpBlock.Paragraph -> Text(
            text = block.text,
            fontSize = 14.sp * fontScale,
            lineHeight = 20.sp * fontScale,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(bottom = 8.dp),
        )
    }
}
