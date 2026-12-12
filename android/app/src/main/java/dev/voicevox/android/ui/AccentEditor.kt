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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * アクセント句エディタ。
 *
 * VOICEVOX エディタの「アクセント」に相当する。モーラ（拍）を横に並べ、
 * 高い拍を塗りつぶしで表現する。左右の矢印で「ここから下がる」位置を動かす。
 *
 * 実装上のメモ: コアの `AccentPhrase.accent` は 1 始まりで、
 * 「accent 番目までのモーラが高い」という意味になる。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccentEditor(
    phrases: List<PhraseUi>,
    onShiftAccent: (index: Int, delta: Int) -> Unit,
    onToggleInterrogative: (index: Int) -> Unit,
    actionRow: (@Composable () -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "アクセント",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            actionRow?.invoke()
        }
        ElevatedCard(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    phrases.forEach { phrase ->
                        PhraseRow(
                            phrase = phrase,
                            onShiftAccent = onShiftAccent,
                            onToggleInterrogative = onToggleInterrogative,
                        )
                    }
                }
                Text(
                    "塗りつぶし＝高い拍。矢印で下がり目を移動できます。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PhraseRow(
    phrase: PhraseUi,
    onShiftAccent: (index: Int, delta: Int) -> Unit,
    onToggleInterrogative: (index: Int) -> Unit,
) {
    val marks = phrase.accentMarks()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { onShiftAccent(phrase.index, -1) },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Default.ArrowDownward,
                    contentDescription = "アクセントを下げる",
                    modifier = Modifier.size(16.dp),
                )
            }
            Row {
                phrase.moras.forEachIndexed { index, mora ->
                    MoraChip(
                        text = mora,
                        high = marks.getOrElse(index) { false },
                        last = index == phrase.moras.lastIndex,
                        interrogative = phrase.isInterrogative && index == phrase.moras.lastIndex,
                    )
                }
            }
            IconButton(
                onClick = { onShiftAccent(phrase.index, +1) },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Default.ArrowUpward,
                    contentDescription = "アクセントを上げる",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            if (phrase.isInterrogative) "疑問文（語尾上げ）" else "たんぱく",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier =
                Modifier.clickable(
                    onClickLabel = "疑問文の語尾上げを切り替え",
                    onClick = { onToggleInterrogative(phrase.index) },
                ),
        )
    }
}

@Composable
private fun MoraChip(
    text: String,
    high: Boolean,
    last: Boolean,
    interrogative: Boolean,
) {
    Box(
        modifier =
            Modifier
                .padding(horizontal = 1.dp)
                .size(width = 26.dp, height = 30.dp)
                .background(
                    color =
                        when {
                            high -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        },
                    shape = RoundedCornerShape(6.dp),
                )
                .then(
                    if (last) {
                        Modifier.border(
                            width = 2.dp,
                            color =
                                if (interrogative) MaterialTheme.colorScheme.secondary
                                else Color.Transparent,
                            shape = RoundedCornerShape(6.dp),
                        )
                    } else {
                        Modifier
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontWeight = if (high) FontWeight.Bold else FontWeight.Normal,
            color =
                if (high) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.labelMedium,
        )
    }
}
