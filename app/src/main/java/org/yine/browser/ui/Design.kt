package org.yine.browser.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.yine.browser.R
import org.yine.browser.data.Scheme

private val Light = lightColorScheme(
    primary = Color(0xFF315DE5), onPrimary = Color.White,
    secondaryContainer = Color(0xFFE5EDFF), onSecondaryContainer = Color(0xFF254DAD),
    primaryContainer = Color(0xFFE7EEFF), onPrimaryContainer = Color(0xFF244DC0),
    background = Color(0xFFF5F7FC), onBackground = Color(0xFF14213D),
    surface = Color.White, onSurface = Color(0xFF14213D),
    surfaceVariant = Color(0xFFEDF1F8), onSurfaceVariant = Color(0xFF60708B),
    outlineVariant = Color(0xFFE1E6EF), outline = Color(0xFF9AA7BD),
    error = Color(0xFFC33C4C), errorContainer = Color(0xFFFFE8EC),
    tertiary = Color(0xFF087D71), tertiaryContainer = Color(0xFFDDF6F0)
)
private val Dark = darkColorScheme(
    primary = Color(0xFFA6C2FF), onPrimary = Color(0xFF102D6C),
    secondaryContainer = Color(0xFF283959), onSecondaryContainer = Color(0xFFCCDBFF),
    primaryContainer = Color(0xFF24396B), onPrimaryContainer = Color(0xFFC4D6FF),
    background = Color(0xFF0D1322), onBackground = Color(0xFFEAF0FF),
    surface = Color(0xFF171F32), onSurface = Color(0xFFEAF0FF),
    surfaceVariant = Color(0xFF222D43), onSurfaceVariant = Color(0xFFA7B4CF),
    outlineVariant = Color(0xFF2C3953), outline = Color(0xFF76839E),
    error = Color(0xFFFFADB4), errorContainer = Color(0xFF57242D),
    tertiary = Color(0xFF7DE5D3), tertiaryContainer = Color(0xFF113E3B)
)

val colors @Composable get() = MaterialTheme.colorScheme
val LocalNight = staticCompositionLocalOf { false }

@Composable
fun YineTheme(scheme: Scheme, privateMode: Boolean, content: @Composable () -> Unit) {
    val night = privateMode || scheme == Scheme.DARK || (scheme == Scheme.AUTO && isSystemInDarkTheme())
    val palette = when {
        privateMode -> Dark.copy(primary = Color(0xFFCDB7FF), primaryContainer = Color(0xFF3C2C68),
            onPrimary = Color(0xFF29174C), onPrimaryContainer = Color(0xFFEADFFF))
        night -> Dark
        else -> Light
    }
    CompositionLocalProvider(LocalNight provides night) {
        MaterialTheme(colorScheme = palette, content = content)
    }
}

@Composable
fun Glyph(@DrawableRes icon: Int, label: String? = null, size: Dp = 22.dp, tint: Color = colors.onSurface) {
    Icon(painterResource(icon), label, Modifier.size(size), tint = tint)
}

@Composable
fun Action(@DrawableRes icon: Int, label: String, tint: Color = colors.onSurface,
           enabled: Boolean = true, size: Dp = 22.dp, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Glyph(icon, label, size, if (enabled) tint else tint.copy(alpha = 0.26f))
    }
}

@Composable
fun RoundGlyph(icon: Int, tint: Color = colors.primary, surface: Color = colors.primaryContainer, size: Dp = 40.dp) {
    Box(Modifier.size(size).background(surface, RoundedCornerShape(size * .34f)), contentAlignment = Alignment.Center) {
        Glyph(icon, size = size * .53f, tint = tint)
    }
}

@Composable
fun Brand(size: Dp = 32.dp) {
    Image(painterResource(R.drawable.yine), null, Modifier.size(size))
}

@Composable
fun SectionTitle(text: String, action: String? = null, onClick: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontWeight = FontWeight.SemiBold, color = colors.onSurface, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick) { Text(action, fontSize = 13.sp) }
    }
}

@Composable
fun Setting(icon: Int, label: String, detail: String? = null, warning: Boolean = false,
            trailing: (@Composable () -> Unit)? = null, action: () -> Unit) {
    val tint = if (warning) colors.error else colors.onSurface
    Row(Modifier.fillMaxWidth().clickable(onClick = action).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
        Glyph(icon, tint = tint, size = 20.dp)
        Column(Modifier.weight(1f)) {
            Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            if (detail != null) Text(detail, fontSize = 12.sp, lineHeight = 17.sp,
                color = colors.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
        }
        if (trailing != null) trailing() else Glyph(R.drawable.ic_chevron_right, size = 17.dp, tint = colors.outline)
    }
}

@Composable
fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surface), content = content)
}

@Composable
fun EmptyState(icon: Int, title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 34.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(64.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(icon, size = 29.dp, tint = colors.primary)
        }
        Text(title, Modifier.padding(top = 6.dp), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Text(detail, fontSize = 13.sp, color = colors.onSurfaceVariant, lineHeight = 20.sp)
    }
}

@Composable
fun Line(text: String, modifier: Modifier = Modifier, secondary: Boolean = false) {
    Text(text, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis,
        fontWeight = if (secondary) FontWeight.Normal else FontWeight.Medium,
        fontSize = if (secondary) 12.sp else 15.sp, lineHeight = if (secondary) 17.sp else 22.sp,
        color = if (secondary) colors.onSurfaceVariant else colors.onSurface)
}

@Composable
fun toolTints(): List<Color> = if (LocalNight.current)
    listOf(Color(0xFF97B2FF), Color(0xFF79DDCB), Color(0xFFC9ADFC), Color(0xFFF2B69A))
else listOf(Color(0xFF3765E1), Color(0xFF078879), Color(0xFF8955D4), Color(0xFFCA693F))
