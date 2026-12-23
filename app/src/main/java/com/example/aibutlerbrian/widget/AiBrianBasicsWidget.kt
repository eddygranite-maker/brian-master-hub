package com.example.aibutlerbrian.widget

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.aibutlerbrian.R
import kotlinx.coroutines.CancellationException

private val KEY_ERROR_TEXT = stringPreferencesKey("basics_widget_error")

private val TextPrimary = Color(0xFFF5F6F8)
private val TextMuted = Color(0xFFB8BEC9)
private val TextWarmOn = Color(0xFFCFF7DB)
private val TextSpotsOn = Color(0xFFB7F5CD)
private val TextOkGold = Color(0xFFE5C07B)
private val TextError = Color(0xFFFFD8D6)

internal data class BasicsWidgetButtonSpec(
    val label: String,
    val actionType: String,
    val keyCode: Int = -1,
    @param:DrawableRes val bgRes: Int,
    val textColor: Color,
    val fontSize: TextUnit = 13.sp,
    val fontWeight: FontWeight = FontWeight.Bold,
)

/**
 * One-page "AI Brian Basics" 4x5 Obsidian home-screen widget.
 *
 * Layout:
 * - Zero outer padding on the widget root; 10 dp inner padding.
 * - Strictly 9 Row children inside the main Column (staying under Glance's 10-child limit).
 * - Optional non-intrusive bottom error pill overlay rendered as a sibling inside the root Box
 *   only when the last command failed.
 */
class AiBrianBasicsWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Single

    override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val prefs = currentState<Preferences>()
            val errorText = prefs[KEY_ERROR_TEXT].orEmpty().trim()
            BasicsWidgetContent(errorText = errorText)
        }
    }

    companion object {
        internal val ACTION_TYPE_KEY = ActionParameters.Key<String>("action_type")
        internal val KEYCODE_KEY = ActionParameters.Key<Int>("keycode")

        internal val ROWS: List<List<BasicsWidgetButtonSpec>> = listOf(
            // Row 1: Big Lamp ON | Big Lamp OFF
            listOf(
                BasicsWidgetButtonSpec(
                    label = "Big Lamp ON",
                    actionType = BasicsWidgetCommandExecutor.ACTION_BIG_LAMP_ON,
                    bgRes = R.drawable.widget_btn_warm_on,
                    textColor = TextWarmOn,
                    fontSize = 13.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "Big Lamp OFF",
                    actionType = BasicsWidgetCommandExecutor.ACTION_BIG_LAMP_OFF,
                    bgRes = R.drawable.widget_btn_dark,
                    textColor = TextMuted,
                    fontSize = 13.sp,
                ),
            ),
            // Row 2: Spots ON | Spots OFF
            listOf(
                BasicsWidgetButtonSpec(
                    label = "Spots ON",
                    actionType = BasicsWidgetCommandExecutor.ACTION_SPOTS_ON,
                    bgRes = R.drawable.widget_btn_green_on,
                    textColor = TextSpotsOn,
                    fontSize = 13.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "Spots OFF",
                    actionType = BasicsWidgetCommandExecutor.ACTION_SPOTS_OFF,
                    bgRes = R.drawable.widget_btn_dark,
                    textColor = TextMuted,
                    fontSize = 13.sp,
                ),
            ),
            // Row 3: Vol - | ▲ | Vol +
            listOf(
                BasicsWidgetButtonSpec(
                    label = "Vol -",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_VOLUME_DOWN,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 13.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "▲",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_DPAD_UP,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 16.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "Vol +",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_VOLUME_UP,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 13.sp,
                ),
            ),
            // Row 4: ◀ | OK | ▶
            listOf(
                BasicsWidgetButtonSpec(
                    label = "◀",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_DPAD_LEFT,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 16.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "OK",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_DPAD_CENTER,
                    bgRes = R.drawable.widget_btn_ok,
                    textColor = TextOkGold,
                    fontSize = 14.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "▶",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_DPAD_RIGHT,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 16.sp,
                ),
            ),
            // Row 5: Back | ▼ | Home
            listOf(
                BasicsWidgetButtonSpec(
                    label = "Back",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_BACK,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 13.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "▼",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_DPAD_DOWN,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 16.sp,
                ),
                BasicsWidgetButtonSpec(
                    label = "Home",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_HOME,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 13.sp,
                ),
            ),
            // Row 6: 1 | 2 | 3
            listOf(
                digitSpec("1", BasicsWidgetCommandExecutor.KEYCODE_1),
                digitSpec("2", BasicsWidgetCommandExecutor.KEYCODE_2),
                digitSpec("3", BasicsWidgetCommandExecutor.KEYCODE_3),
            ),
            // Row 7: 4 | 5 | 6
            listOf(
                digitSpec("4", BasicsWidgetCommandExecutor.KEYCODE_4),
                digitSpec("5", BasicsWidgetCommandExecutor.KEYCODE_5),
                digitSpec("6", BasicsWidgetCommandExecutor.KEYCODE_6),
            ),
            // Row 8: 7 | 8 | 9
            listOf(
                digitSpec("7", BasicsWidgetCommandExecutor.KEYCODE_7),
                digitSpec("8", BasicsWidgetCommandExecutor.KEYCODE_8),
                digitSpec("9", BasicsWidgetCommandExecutor.KEYCODE_9),
            ),
            // Row 9: TV Guide | 0 | Mute
            listOf(
                BasicsWidgetButtonSpec(
                    label = "TV Guide",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_TV_GUIDE,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_GUIDE,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextOkGold,
                    fontSize = 12.sp,
                ),
                digitSpec("0", BasicsWidgetCommandExecutor.KEYCODE_0),
                BasicsWidgetButtonSpec(
                    label = "Mute",
                    actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                    keyCode = BasicsWidgetCommandExecutor.KEYCODE_VOLUME_MUTE,
                    bgRes = R.drawable.widget_btn_nav,
                    textColor = TextPrimary,
                    fontSize = 13.sp,
                ),
            ),
        )

        private fun digitSpec(digit: String, keyCode: Int): BasicsWidgetButtonSpec =
            BasicsWidgetButtonSpec(
                label = digit,
                actionType = BasicsWidgetCommandExecutor.ACTION_TCL_KEYEVENT,
                keyCode = keyCode,
                bgRes = R.drawable.widget_btn_dark,
                textColor = TextPrimary,
                fontSize = 15.sp,
            )
    }
}

@Composable
private fun BasicsWidgetContent(errorText: String) {
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(ImageProvider(R.drawable.widget_basics_bg)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Exactly 9 Row children (no Spacers) so Column stays strictly under Glance's 10-child limit.
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            AiBrianBasicsWidget.ROWS.forEach { rowSpecs ->
                Row(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowSpecs.forEach { spec ->
                        BasicsWidgetButton(spec = spec)
                    }
                }
            }
        }

        if (errorText.isNotEmpty()) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .background(ImageProvider(R.drawable.widget_error_pill))
                        .clickable(
                            onClick = actionRunCallback<AiBrianBasicsActionCallback>(
                                actionParametersOf(
                                    AiBrianBasicsWidget.ACTION_TYPE_KEY to BasicsWidgetCommandExecutor.ACTION_DISMISS_ERROR,
                                )
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = errorText,
                        maxLines = 1,
                        style = TextStyle(
                            color = ColorProvider(TextError),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.BasicsWidgetButton(spec: BasicsWidgetButtonSpec) {
    val params = if (spec.keyCode > 0) {
        actionParametersOf(
            AiBrianBasicsWidget.ACTION_TYPE_KEY to spec.actionType,
            AiBrianBasicsWidget.KEYCODE_KEY to spec.keyCode,
        )
    } else {
        actionParametersOf(
            AiBrianBasicsWidget.ACTION_TYPE_KEY to spec.actionType,
        )
    }

    Box(
        modifier = GlanceModifier
            .defaultWeight()
            .fillMaxHeight()
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(ImageProvider(spec.bgRes))
                .clickable(
                    onClick = actionRunCallback<AiBrianBasicsActionCallback>(params)
                )
                .padding(horizontal = 4.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = spec.label,
                maxLines = 1,
                style = TextStyle(
                    color = ColorProvider(spec.textColor),
                    fontSize = spec.fontSize,
                    fontWeight = spec.fontWeight,
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

/**
 * Public zero-argument constructor ActionCallback invoked by Glance widget taps.
 * Runs all Tuya Cloud & Living Room TCL ADB commands off the main thread without
 * ever calling startForegroundService.
 */
class AiBrianBasicsActionCallback : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        val actionType = parameters[AiBrianBasicsWidget.ACTION_TYPE_KEY].orEmpty()
        if (actionType.isBlank()) return

        if (actionType == BasicsWidgetCommandExecutor.ACTION_DISMISS_ERROR) {
            setWidgetError(context, glanceId, null)
            return
        }

        val keyCode = parameters[AiBrianBasicsWidget.KEYCODE_KEY] ?: -1
        try {
            val result = BasicsWidgetCommandExecutor.executeAction(
                context = context.applicationContext,
                actionType = actionType,
                keyCode = keyCode,
            )
            if (result.isSuccess) {
                setWidgetError(context, glanceId, null)
            } else {
                val shortErr = BasicsWidgetCommandExecutor.formatShortError(
                    error = result.exceptionOrNull(),
                    fallback = "Command failed",
                )
                setWidgetError(context, glanceId, shortErr)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val shortErr = BasicsWidgetCommandExecutor.formatShortError(e, "Command failed")
            runCatching { setWidgetError(context, glanceId, shortErr) }
        }
    }

    private suspend fun setWidgetError(
        context: Context,
        glanceId: GlanceId,
        errorMessage: String?,
    ) {
        var changed = false
        updateAppWidgetState(context, PreferencesGlanceStateDefinition, glanceId) { prefs ->
            val current = prefs[KEY_ERROR_TEXT].orEmpty()
            val next = errorMessage.orEmpty().trim()
            if (current == next) {
                prefs
            } else {
                changed = true
                prefs.toMutablePreferences().apply {
                    if (next.isEmpty()) remove(KEY_ERROR_TEXT) else this[KEY_ERROR_TEXT] = next
                }
            }
        }
        if (changed) {
            AiBrianBasicsWidget().update(context, glanceId)
        }
    }
}

class AiBrianBasicsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AiBrianBasicsWidget()
}
