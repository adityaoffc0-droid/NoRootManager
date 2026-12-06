package com.aditzmods.norootmanager.ui

import android.app.Activity
import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.aditzmods.norootmanager.fs.Fs

/** Preferensi sederhana (tema, file tersembunyi, urutan). */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    fun theme(c: Context): Int = sp(c).getInt("theme", 0)
    fun setTheme(c: Context, v: Int) = sp(c).edit().putInt("theme", v).apply()
    fun hidden(c: Context): Boolean = sp(c).getBoolean("hidden", false)
    fun setHidden(c: Context, v: Boolean) = sp(c).edit().putBoolean("hidden", v).apply()
    fun sort(c: Context): Int = sp(c).getInt("sort", 0)
    fun setSort(c: Context, v: Int) = sp(c).edit().putInt("sort", v).apply()
}

/** 0 = ikuti sistem, 1 = cerah, 2 = gelap */
object ThemeState {
    var mode by mutableStateOf(0)
    fun set(ctx: Context, m: Int) { mode = m; Prefs.setTheme(ctx, m) }
}

/** Status izin "Kelola semua file". Di-refresh tiap onResume. */
object Perm {
    var allFiles by mutableStateOf(false)
    fun refresh() { allFiles = Fs.hasAll() }
}

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2F5BEA), onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE5FF), onPrimaryContainer = Color(0xFF0B2A78),
    secondary = Color(0xFF5B6272), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6EAF4), onSecondaryContainer = Color(0xFF1C2333),
    background = Color(0xFFF5F6FA), onBackground = Color(0xFF15181F),
    surface = Color.White, onSurface = Color(0xFF15181F),
    surfaceVariant = Color(0xFFE9ECF3), onSurfaceVariant = Color(0xFF5B6272),
    outline = Color(0xFFC5CAD6), outlineVariant = Color(0xFFE1E4EC),
    error = Color(0xFFD93A3A), onError = Color.White,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF9FAFD),
    surfaceContainer = Color(0xFFF1F3F9), surfaceContainerHigh = Color(0xFFEBEEF6),
    surfaceContainerHighest = Color(0xFFE4E8F1)
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF0A1A3A),
    primaryContainer = Color(0xFF223E73), onPrimaryContainer = Color(0xFFD6E3FF),
    secondary = Color(0xFFA9AFBD), onSecondary = Color(0xFF14171E),
    secondaryContainer = Color(0xFF2A2F3A), onSecondaryContainer = Color(0xFFE2E6F0),
    background = Color(0xFF111318), onBackground = Color(0xFFE4E6EB),
    surface = Color(0xFF181B21), onSurface = Color(0xFFE4E6EB),
    surfaceVariant = Color(0xFF232731), onSurfaceVariant = Color(0xFFA9AFBD),
    outline = Color(0xFF3B4150), outlineVariant = Color(0xFF2A2F3A),
    error = Color(0xFFFF8A8A), onError = Color(0xFF3A0000),
    surfaceContainerLowest = Color(0xFF0D0F13), surfaceContainerLow = Color(0xFF161920),
    surfaceContainer = Color(0xFF1B1F27), surfaceContainerHigh = Color(0xFF232833),
    surfaceContainerHighest = Color(0xFF2B313E)
)

@Suppress("DEPRECATION")
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = when (ThemeState.mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val scheme = if (dark) DarkScheme else LightScheme
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val w = (view.context as Activity).window
            w.statusBarColor = scheme.background.toArgb()
            w.navigationBarColor = scheme.background.toArgb()
            val c = WindowCompat.getInsetsController(w, view)
            c.isAppearanceLightStatusBars = !dark
            c.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = scheme,
        shapes = Shapes(
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(14.dp),
            large = RoundedCornerShape(20.dp)
        ),
        content = content
    )
}
