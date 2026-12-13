package dev.voicevox.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * アクセント句エディタ。
 *
 * モードは 3 つ:
 * - [FineEditMode.Accent] : 拍をタップして高い / 低いを切り替える（従来の矢印も残す）
 * - [FineEditMode.Pitch]  : 拍を選んでピッチ（Hz）をスライダーで動かす
 * - [FineEditMode.Length] : 拍を選んで音素の長さ（ms）をスライダーで動かす
 *
 * 実装上のメモ: コアの `AccentPhrase.accent` は 1 始まりで、
 * 「accent 番目までのモーラが高い」という意味になる。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccentEditor(
    phrases: List<PhraseUi>,
    mode: FineEditMode,
    selectedMora: Pair<Int, Int>?,
    moraEdited: Boolean,
    onModeChange: (FineEditMode) -> Unit,
    onShiftAccent: (index: Int, delta: Int) -> Unit,
    onToggleInterrogative: (index: Int) -> Unit,
    onMoraClick: (phraseIndex: Int, moraIndex: Int) -> Unit,
    onPhrasePitchShift: (phraseIndex: Int, deltaHz: Float) -> Unit,
    onResetEdits: () -> Unit,
    actionRow: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "アクセント・音高",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            actionRow?.invoke()
        }

        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FineEditMode.entries.forEachIndexed { index, entry ->
                SegmentedButton(
                    selected = mode == entry,
                    onClick = { onModeChange(entry) },
                    shape = SegmentedButtonDefaults.itemShape(index, FineEditMode.entries.size),
                    label = {
                        Text(
                            when (entry) {
                                FineEditMode.Accent -> "高さ"
                                FineEditMode.Pitch -> "ピッチ"
                                FineEditMode.Length -> "長さ"
                            },
                            fontSize = 12.sp,
                        )
                    },
                )
            }
        }

        phrases.forEach { phrase ->
            PhraseRow(
                phrase = phrase,
                mode = mode,
                selectedMora = selectedMora,
                onShiftAccent = onShiftAccent,
                onToggleInterrogative = onToggleInterrogative,
                onMoraClick = onMoraClick,
                onPhrasePitchShift = onPhrasePitchShift,
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text =
                    when (mode) {
                        FineEditMode.Accent -> "塗りつぶし＝高い拍。拍をタップすると高低が切り替わります。"
                        FineEditMode.Pitch -> "拍をタップして選び、下のスライダーでピッチを調整します。"
                        FineEditMode.Length -> "拍をタップして選び、下のスライダーで音の長さを調整します。"
                    },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (moraEdited) {
                TextButton(onClick = onResetEdits) { Text("編集を戻す", fontSize = 12.sp) }
            }
        }
    }
}

@Composable
private fun PhraseRow(
    phrase: PhraseUi,
    mode: FineEditMode,
    selectedMora: Pair<Int, Int>?,
    onShiftAccent: (index: Int, delta: Int) -> Unit,
    onToggleInterrogative: (index: Int) -> Unit,
    onMoraClick: (phraseIndex: Int, moraIndex: Int) -> Unit,
    onPhrasePitchShift: (phraseIndex: Int, deltaHz: Float) -> Unit,
) {
    val marks = phrase.accentMarks()
    // 句の中のピッチ幅を、チップの高さ（棒）として可視化する
    val pitches = phrase.moras.map { it.pitch }
    val minPitch = pitches.minOrNull() ?: 0.0
    val maxPitch = pitches.maxOrNull() ?: 0.0

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { onShiftAccent(phrase.index, -1) },
                modifier = Modifier.size(26.dp),
            ) {
                Icon(
                    Icons.Default.ArrowDownward,
                    contentDescription = "アクセントを下げる",
                    modifier = Modifier.size(16.dp),
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                phrase.moras.forEachIndexed { index, mora ->
                    MoraChip(
                        mora = mora,
                        high = marks.getOrElse(index) { false },
                        selected = selectedMora == (phrase.index to index),
                        interrogative = phrase.isInterrogative && index == phrase.moras.lastIndex,
                        mode = mode,
                        pitchRatio =
                            if (maxPitch - minPitch < 1e-3) {
                                0.5f
                            } else {
                                ((mora.pitch - minPitch) / (maxPitch - minPitch)).toFloat()
                            },
                        onClick = { onMoraClick(phrase.index, index) },
                    )
                }
            }
            IconButton(
                onClick = { onShiftAccent(phrase.index, +1) },
                modifier = Modifier.size(26.dp),
            ) {
                Icon(
                    Icons.Default.ArrowUpward,
                    contentDescription = "アクセントを上げる",
                    modifier = Modifier.size(16.dp),
                )
            }
            Column(Modifier.padding(start = 4.dp)) {
                Text(
                    text = "/${phrase.accent}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (phrase.isInterrogative) "疑問文（語尾上げ）" else "たんぱく",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier =
                    Modifier.clickable(
                        onClickLabel = "疑問文の語尾上げを切り替え",
                        onClick = { onToggleInterrogative(phrase.index) },
                    ),
            )
            if (mode == FineEditMode.Pitch) {
                TextButton(
                    onClick = { onPhrasePitchShift(phrase.index, -5f) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("句 -5Hz", fontSize = 11.sp) }
                TextButton(
                    onClick = { onPhrasePitchShift(phrase.index, +5f) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                ) { Text("句 +5Hz", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun MoraChip(
    mora: MoraUi,
    high: Boolean,
    selected: Boolean,
    interrogative: Boolean,
    mode: FineEditMode,
    pitchRatio: Float,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier =
                Modifier
                    .padding(horizontal = 1.dp)
                    .size(width = 30.dp, height = 34.dp)
                    .background(
                        color =
                            when {
                                high -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            },
                        shape = RoundedCornerShape(6.dp),
                    )
                    .then(
                        if (selected || (interrogative && mode == FineEditMode.Accent)) {
                            Modifier.border(
                                width = 2.dp,
                                color =
                                    if (selected) MaterialTheme.colorScheme.tertiary
                                    else MaterialTheme.colorScheme.secondary,
                                shape = RoundedCornerShape(6.dp),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clickable(onClickLabel = "${mora.text} を選択", onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = mora.text,
                fontWeight = if (high) FontWeight.Bold else FontWeight.Normal,
                color =
                    if (high) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelMedium,
            )
            // ピッチの目安を下端のバーで示す（ピッチ編集モードのみ）
            if (mode == FineEditMode.Pitch) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 2.dp)
                            .width((4 + 22 * pitchRatio).dp)
                            .size(width = (4 + 22 * pitchRatio).dp, height = 2.dp)
                            .background(
                                color =
                                    if (high) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = RoundedCornerShape(1.dp),
                            ),
                )
            }
        }
        if (mode == FineEditMode.Length) {
            Text(
                text = "${mora.totalLengthMs.roundToInt()}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (mode == FineEditMode.Pitch) {
            Text(
                text = "${mora.pitch.roundToInt()}",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 選択中の拍を動かすスライダー（ピッチ / 長さ）。 */
@Composable
fun MoraFineTuner(
    selected: Triple<Int, Int, MoraUi>?,
    mode: FineEditMode,
    onPitchChange: (Float) -> Unit,
    onLengthChange: (Float) -> Unit,
) {
    if (mode == FineEditMode.Accent) return
    if (selected == null) {
        Text(
            text = "拍をタップして選ぶと、ここで微調整できます。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    val (_, _, mora) = selected
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = "「${mora.text}」を調整",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
        if (mode == FineEditMode.Pitch) {
            SliderRow(
                label = "ピッチ",
                value = mora.pitch.toFloat(),
                range = 50f..600f,
                onChange = onPitchChange,
                format = { "${it.roundToInt()} Hz" },
            )
            Text(
                text = "抑揚スライダーとの掛け算で最終的な高さが決まります。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            SliderRow(
                label = "長さ",
                value = mora.totalLengthMs.toFloat(),
                range = 30f..400f,
                onChange = onLengthChange,
                format = { "${it.roundToInt()} ms" },
            )
            Text(
                text =
                    if (mora.consonant == null) {
                        "母音のみの拍です（${mora.vowel ?: "-"}）"
                    } else {
                        "子音 ${mora.consonant} と母音 ${mora.vowel ?: "-"} に比率を保って配分します。"
                    },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** ラベル + スライダー + 値の 1 行。EditorScreen からも使う。 */
@Composable
fun SliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    format: (Float) -> String,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(52.dp))
        Slider(
            value = value.coerceIn(range),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f),
        )
        Text(
            format(value),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(60.dp),
            textAlign = TextAlign.End,
        )
    }
}
