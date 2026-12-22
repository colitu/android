package com.v2ray.ang.colitu.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Grouped list, iOS/Telegram style: one dark card whose rows are split by
 * hairlines, instead of a bordered box per row. Use [ColituGroup] with
 * [ColituGroupRow] children (and [ColituGroupDivider] between them, or let
 * [ColituGroup] add them with `rows`).
 *
 *     ColituGroupHeader("АККАУНТ")
 *     ColituGroup(
 *         { ColituGroupRow("Устройства", value = "3 из 5", onClick = …) },
 *         { ColituGroupRow("Двухэтапная проверка", value = "Выкл", onClick = …) },
 *     )
 */
@Composable
fun ColituGroup(vararg rows: @Composable () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(ColituRadius.md)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(ColituColors.surface)
            .border(1.dp, ColituColors.line, shape),
    ) {
        rows.forEachIndexed { index, row ->
            if (index > 0) ColituGroupDivider()
            row()
        }
    }
}

/** Small caps section title above a group (same look as the Locations headers). */
@Composable
fun ColituGroupHeader(text: String, modifier: Modifier = Modifier) {
    CText(
        text.uppercase(),
        ColituText.small,
        modifier.fillMaxWidth().padding(start = 6.dp, top = 18.dp, bottom = 8.dp),
        color = ColituColors.dim,
        size = 12.sp,
        weight = androidx.compose.ui.text.font.FontWeight.SemiBold,
    )
}

/** Hairline between rows, indented to the text column. */
@Composable
fun ColituGroupDivider(indent: Dp = 16.dp) {
    Box(
        Modifier
            .padding(start = indent)
            .fillMaxWidth()
            .height(1.dp)
            .background(ColituColors.line),
    )
}

/** Tap target of a row: a soft fill while pressed, and a focus mark that the card's clip cannot cut (TV). */
@Composable
private fun Modifier.groupRowPress(onClick: (() -> Unit)?): Modifier {
    if (onClick == null) return this
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    return this
        .then(if (pressed) Modifier.background(ColituColors.glass10) else Modifier)
        .rowFocus(interaction)
        .clickable(interactionSource = interaction, indication = null, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
}

/**
 * One row: optional icon (quiet, not the bright lavender disc), title, at most
 * one short sentence of [subtitle] (it may wrap once, never cut), and on the right a [value] text, a [trailing] slot
 * (toggle, badge) and a chevron when [onClick] is set and [trailing] is not.
 */
@Composable
fun ColituGroupRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    value: String? = null,
    valueColor: Color = ColituColors.dim,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .groupRowPress(onClick)
            .heightIn(min = 54.dp)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(ColituColors.surface2),
                contentAlignment = Alignment.Center,
            ) { ColituIcon(icon, ColituColors.muted, 17.dp) }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            CText(title, ColituText.label, color = ColituColors.text, size = 15.sp, maxLines = 1)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                CText(subtitle, ColituText.small, color = ColituColors.dim, size = 12.5.sp, maxLines = 2)
            }
        }
        if (value != null) {
            Spacer(Modifier.width(8.dp))
            CText(value, ColituText.small, color = valueColor, size = 13.5.sp, maxLines = 1)
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        } else if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            ColituIcon(ColituIcons.ChevronRight, ColituColors.dim, 16.dp)
        }
    }
}
