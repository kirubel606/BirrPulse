package com.mysuperapp.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.mysuperapp.parser.Accounts

/** BirrPulse brand colours (emerald + slate, rose for money out). */
object Brand {
    val emerald50 = Color(0xFFECFDF5)
    val emerald100 = Color(0xFFD1FAE5)
    val emerald200 = Color(0xFFA7F3D0)
    val emerald300 = Color(0xFF6EE7B7)
    val emerald400 = Color(0xFF34D399)
    val emerald500 = Color(0xFF10B981)
    val emerald600 = Color(0xFF059669)
    val emerald700 = Color(0xFF047857)
    val emerald800 = Color(0xFF065F46)
    val emerald900 = Color(0xFF064E3B)
    val emerald950 = Color(0xFF022C22)
    val forest = Color(0xFF0A2E1F)

    val slate50 = Color(0xFFF8FAFC)
    val slate100 = Color(0xFFF1F5F9)
    val slate200 = Color(0xFFE2E8F0)
    val slate300 = Color(0xFFCBD5E1)
    val slate400 = Color(0xFF94A3B8)
    val slate500 = Color(0xFF64748B)
    val slate600 = Color(0xFF475569)
    val slate700 = Color(0xFF334155)
    val slate800 = Color(0xFF1E293B)
    val slate900 = Color(0xFF0F172A)

    val rose50 = Color(0xFFFFF1F2)
    val rose100 = Color(0xFFFFE4E6)
    val rose300 = Color(0xFFFDA4AF)
    val rose500 = Color(0xFFF43F5E)
    val rose600 = Color(0xFFE11D48)
    val amber50 = Color(0xFFFFFBEB)
    val amber100 = Color(0xFFFEF3C7)
    val amber600 = Color(0xFFD97706)
    val amber700 = Color(0xFFB45309)
    val sky600 = Color(0xFF0284C7)

    val hero = Brush.linearGradient(listOf(emerald900, emerald700, emerald950))
    val logo = Brush.linearGradient(listOf(emerald500, emerald800))

    /** Card gradient per account: CBE purple→indigo, telebirr sky→cyan, saving emerald→teal. */
    fun accountGradient(key: String): Brush = Brush.linearGradient(accountColors(key))

    fun accountColors(key: String): List<Color> = when {
        Accounts.isCbe(key) -> listOf(Color(0xFF581C87), Color(0xFF1E1B4B))
        key == Accounts.TELEBIRR -> listOf(Color(0xFF0369A1), Color(0xFF164E63))
        key == Accounts.TELEBIRR_SAVING || key == Accounts.TELEBIRR_SINQ -> listOf(Color(0xFF047857), Color(0xFF134E4A))
        else -> listOf(Color(0xFFB45309), Color(0xFF78350F))
    }

    /** Solid accent of an account (for badges and chart legends). */
    fun accountAccent(key: String): Color = when {
        Accounts.isCbe(key) -> Color(0xFF7C3AED)
        key == Accounts.TELEBIRR -> Color(0xFF0284C7)
        key == Accounts.TELEBIRR_SAVING || key == Accounts.TELEBIRR_SINQ -> emerald600
        else -> amber600
    }

    /** Short badge text: "CBE", "telebirr", "Saving". */
    fun shortName(key: String): String = when {
        Accounts.isCbe(key) -> "CBE"
        key == Accounts.TELEBIRR -> "telebirr"
        key == Accounts.TELEBIRR_SAVING || key == Accounts.TELEBIRR_SINQ -> "Saving"
        else -> "Account"
    }

    /** Second line on a wallet card: "••0497", "Wallet", "Saving / Sinq". */
    fun mask(key: String): String = when {
        Accounts.isCbe(key) -> "•••• " + Accounts.cbeTrailing(key)
        key == Accounts.TELEBIRR -> "Wallet"
        key == Accounts.TELEBIRR_SAVING || key == Accounts.TELEBIRR_SINQ -> "Saving · Sinq"
        else -> key
    }
}

private val scheme = lightColorScheme(
    primary = Brand.emerald700,
    onPrimary = Color.White,
    primaryContainer = Brand.emerald100,
    onPrimaryContainer = Brand.emerald900,
    secondary = Brand.emerald600,
    secondaryContainer = Brand.emerald50,
    onSecondaryContainer = Brand.emerald800,
    background = Brand.slate50,
    onBackground = Brand.slate900,
    surface = Color.White,
    onSurface = Brand.slate900,
    surfaceVariant = Brand.slate100,
    onSurfaceVariant = Brand.slate500,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    outline = Brand.slate300,
    outlineVariant = Brand.slate200,
    error = Brand.rose600,
)

private val base = Typography()
private val typography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.3).sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.Bold),
    titleSmall = base.titleSmall.copy(fontWeight = FontWeight.Bold),
    labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp),
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
