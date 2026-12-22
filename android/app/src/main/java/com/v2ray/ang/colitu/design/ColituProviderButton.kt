package com.v2ray.ang.colitu.design

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Sign-in method buttons, as on colitu.com/login: Google (white, four-colour
 * G), Telegram (Telegram blue) and the plain e-mail ones (dark glass + icon).
 */
enum class ColituProvider { Google, Telegram, Plain }

private fun mark(name: String, vararg layers: Pair<String, Color>): ImageVector {
    val builder = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    for ((data, color) in layers) {
        builder.addPath(pathData = PathParser().parsePathString(data).toNodes(), fill = SolidColor(color))
    }
    return builder.build()
}

object ColituProviderMarks {
    /** Google's G (same paths as the website's GoogleMark). */
    val Google: ImageVector = mark(
        "google",
        "M22.6 12.3c0-.8-.1-1.5-.2-2.3H12v4.3h5.9a5 5 0 0 1-2.2 3.3v2.8h3.6c2.1-1.9 3.3-4.8 3.3-8.1Z" to Color(0xFF4285F4),
        "M12 23c3 0 5.5-1 7.3-2.7l-3.6-2.8c-1 .7-2.2 1.1-3.7 1.1-2.9 0-5.3-1.9-6.2-4.5H2.1v2.9A11 11 0 0 0 12 23Z" to Color(0xFF34A853),
        "M5.8 14.1a6.6 6.6 0 0 1 0-4.2V7H2.1a11 11 0 0 0 0 9.9l3.7-2.8Z" to Color(0xFFFBBC05),
        "M12 5.4c1.6 0 3.1.6 4.2 1.7l3.2-3.2A11 11 0 0 0 2.1 7l3.7 2.9C6.7 7.3 9.1 5.4 12 5.4Z" to Color(0xFFEA4335),
    )

    /** Telegram's paper plane on a white disc (the website's TelegramMark). */
    val Telegram: ImageVector = mark(
        "telegram",
        "M12 1a11 11 0 1 0 0 22a11 11 0 1 0 0-22Z" to Color.White,
        "M17.9 7.1 15.6 17.6c-.2.8-.6 1-1.3.6l-3.4-2.5-1.7 1.6c-.2.2-.3.3-.7.3l.3-3.5 6.4-5.8c.3-.2-.1-.4-.4-.2l-7.9 5-3.4-1.1c-.7-.2-.8-.7.2-1.1l13.3-5.1c.6-.2 1.2.1 1 1.1Z" to Color(0xFF2AABEE),
    )
}

@Composable
fun ColituProviderButton(
    label: String,
    onClick: (() -> Unit)?,
    provider: ColituProvider,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    val shape = RoundedCornerShape(50)
    val (bg, fg) = when (provider) {
        ColituProvider.Google -> Color.White to Color(0xFF1F1F1F)
        ColituProvider.Telegram -> Color(0xFF2AABEE) to Color.White
        ColituProvider.Plain -> ColituColors.surface2 to ColituColors.text
    }
    Row(
        modifier
            .semantics { contentDescription = label }
            .pressable(onClick)
            .alpha(if (onClick != null) 1f else 0.5f)
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .background(bg)
            .then(if (provider == ColituProvider.Plain) Modifier.border(1.dp, ColituColors.lineStrong, shape) else Modifier)
            .padding(horizontal = 22.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (provider) {
            ColituProvider.Google -> Image(rememberVectorPainter(ColituProviderMarks.Google), null, Modifier.size(20.dp))
            ColituProvider.Telegram -> Image(rememberVectorPainter(ColituProviderMarks.Telegram), null, Modifier.size(22.dp))
            ColituProvider.Plain -> if (icon != null) ColituIcon(icon, fg, 19.dp)
        }
        Spacer(Modifier.width(10.dp))
        CText(label, ColituText.label, color = fg, size = 15.5.sp, maxLines = 1)
    }
}
