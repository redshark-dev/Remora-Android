package io.github.redshark_dev.remora

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun BoxScope.CrashNotice(crashes: Crashes, sunk: MutableFloatState) =
    Notice(crashes, R.drawable.ic_warning, stringResource(R.string.crashed), stringResource(R.string.about_crashed), R.string.look_at, sunk, crashes::show, crashes::dismiss) {
        Action(R.string.look_at, busy = false, it, white = true, crashes::show)
    }

@Composable
fun BoxScope.CrashSheet(report: Report, closed: suspend () -> Unit) {
    val colours = systemColours()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheet = remember { Sheet(scope) }
    LaunchedEffect(sheet) {
        sheet.show()
        snapshotFlow { sheet.visible }.first { !it }
        closed()
    }
    BackHandler(sheet.open, sheet::close)
    val bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
    val name = stringResource(R.string.crashed)
    Scrim(sheet)
    SheetFrame(sheet, name, Modifier.align(Alignment.BottomCenter).fillMaxHeight(0.66f).wrapContentHeight(Alignment.Bottom), colours, {
        Bar(colours, R.drawable.ic_down, R.string.close, sheet::close, Modifier.padding(bottom = bottom)) {
            PillButton(R.drawable.ic_share, R.string.share, colours, white = true) { context.shareText(report.text) }
        }
    }) {
        BasicText(name, Modifier.padding(16.dp, 12.dp), titleType.copy(colours.text))
        LazyColumn(contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, bottom + underBar())) {
            item { BasicText(stringResource(R.string.all_shared), style = textType.copy(colours.secondary)) }
            item {
                Row(Modifier.padding(vertical = 16.dp)) {
                    Fact(report.version, R.string.remora, colours)
                    Fact(report.android, R.string.android, colours)
                    Fact(report.phone, R.string.phone, colours)
                }
            }
            item { Heading(R.string.before_crash, colours) }
            itemsIndexed(report.steps) { index, step -> Passed(step, index == 0, index == report.steps.lastIndex, colours) }
            item { Heading(R.string.error, colours, Modifier.padding(top = 16.dp)) }
            item { BasicText(report.error, Modifier.padding(bottom = 4.dp), textType.copy(colours.text)) }
            items(report.places) { BasicText(it, style = metaType.copy(colours.secondary)) }
        }
    }
}

@Composable
private fun RowScope.Fact(value: String, @StringRes of: Int, colours: Colours) = Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
    BasicText(value, style = textType.copy(colours.text, fontWeight = FontWeight.SemiBold))
    BasicText(stringResource(of), style = metaType.copy(colours.secondary))
}

@Composable
private fun Heading(@StringRes text: Int, colours: Colours, modifier: Modifier = Modifier) =
    BasicText(stringResource(text), modifier.padding(bottom = 4.dp), buttonType.copy(colours.secondary))

/** A dot on the line that joins all steps. The last one stands out. */
@Composable
private fun Passed(step: String, first: Boolean, last: Boolean, colours: Colours) = BasicText(
    step,
    Modifier
        .fillMaxWidth()
        .drawBehind {
            val centre = Offset(4.dp.toPx(), size.height / 2)
            if (!first) drawLine(colours.chosen, Offset(centre.x, 0f), centre, 2.dp.toPx())
            if (!last) drawLine(colours.chosen, centre, Offset(centre.x, size.height), 2.dp.toPx())
            drawCircle(if (last) colours.text else colours.secondary, (if (last) 4 else 3).dp.toPx(), centre)
        }
        .padding(start = 24.dp, top = 4.dp, bottom = 4.dp),
    textType.copy(colours.text, fontWeight = if (last) FontWeight.SemiBold else null),
)

/** Stands in for the app after a crash at its start, with nothing of it loaded. Closing the report starts the app. */
class CrashActivity : ComponentActivity() {
    private val app get() = application as Remora

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            app.crashes.look()
            val report = app.crashes.last ?: return@launch start()
            setContent {
                CompositionLocalProvider(LocalIndication provides Press) {
                    val colours = systemColours()
                    Box(Modifier.fillMaxSize().ground { colours.background }) { CrashSheet(report, ::start) }
                }
            }
        }
    }

    private suspend fun start() {
        app.crashes.dismiss()
        app.load()
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }
}
