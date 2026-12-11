package com.apusapp.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Apus 2026 Brand Colors - Vibrant Coral Orange & Modern Off-White Accents
val ApusCoral = Color(0xFFFE5844)
val ApusCoralLight = Color(0xFFFFF0EE)
val ApusCoralDark = Color(0xFFE03E29)
val ApusCoralGradientStart = Color(0xFFFF6F59)
val ApusCoralGradientEnd = Color(0xFFE63920)

val PrimaryLight = Color(0xFFFE5844)
val OnPrimaryLight = Color(0xFFFFFFFF)
val PrimaryContainerLight = Color(0xFFFFF0EE)
val OnPrimaryContainerLight = Color(0xFF670E04)

val SecondaryLight = Color(0xFF2B2D42)
val OnSecondaryLight = Color(0xFFFFFFFF)
val SecondaryContainerLight = Color(0xFFF1F5F9)
val OnSecondaryContainerLight = Color(0xFF1E293B)

val TertiaryLight = Color(0xFF2563EB)
val OnTertiaryLight = Color(0xFFFFFFFF)
val TertiaryContainerLight = Color(0xFFDBEAFE)
val OnTertiaryContainerLight = Color(0xFF1E40AF)

val BackgroundLight = Color(0xFFF8F9FC)
val OnBackgroundLight = Color(0xFF191C1E)
val SurfaceLight = Color(0xFFFFFFFF)
val OnSurfaceLight = Color(0xFF191C1E)
val SurfaceVariantLight = Color(0xFFF0F2F6)
val OnSurfaceVariantLight = Color(0xFF64748B)

// Dark Theme Colors - Pure Neutral Obsidian & Charcoal (zero blue/brown tint) with Coral Accents
val PrimaryDark = Color(0xFFFF6B54)
val OnPrimaryDark = Color(0xFFFFFFFF)
val PrimaryContainerDark = Color(0xFF2B1816)
val OnPrimaryContainerDark = Color(0xFFFF8E7B)

val SecondaryDark = Color(0xFFA3A3A3)
val OnSecondaryDark = Color(0xFF121212)
val SecondaryContainerDark = Color(0xFF222222)
val OnSecondaryContainerDark = Color(0xFFE5E5E5)

val TertiaryDark = Color(0xFF60A5FA)
val OnTertiaryDark = Color(0xFF121212)
val TertiaryContainerDark = Color(0xFF1F2937)
val OnTertiaryContainerDark = Color(0xFFDBEAFE)

val BackgroundDark = Color(0xFF0D0D0D)
val OnBackgroundDark = Color(0xFFF4F4F4)
val SurfaceDark = Color(0xFF161616)
val OnSurfaceDark = Color(0xFFF4F4F4)
val SurfaceVariantDark = Color(0xFF212121)
val OnSurfaceVariantDark = Color(0xFFA3A3A3)
val SurfaceContainerLowestDark = Color(0xFF090909)
val SurfaceContainerLowDark = Color(0xFF121212)
val SurfaceContainerDark = Color(0xFF1A1A1A)
val SurfaceContainerHighDark = Color(0xFF222222)
val SurfaceContainerHighestDark = Color(0xFF2B2B2B)
val OutlineDark = Color(0xFF3A3A3A)
val OutlineVariantDark = Color(0xFF282828)

// Category & Feature Accent Colors
val AccentEmerald = Color(0xFF10B981)
val AccentEmeraldContainer = Color(0xFFD1FAE5)
val AccentBlue = Color(0xFF3B82F6)
val AccentBlueContainer = Color(0xFFDBEAFE)
val AccentPurple = Color(0xFF8B5CF6)
val AccentPurpleContainer = Color(0xFFEDE9FE)
val AccentAmber = Color(0xFFF59E0B)
val AccentAmberContainer = Color(0xFFFEF3C7)
val AccentRose = Color(0xFFF43F5E)
val AccentRoseContainer = Color(0xFFFFE4E6)
val AccentIndigo = Color(0xFF6366F1)
val AccentIndigoContainer = Color(0xFFE0E7FF)

// Gradient Brushes
val ApusBrandGradient = Brush.linearGradient(
    colors = listOf(Color(0xFFFF725E), Color(0xFFFE5844), Color(0xFFE03E29))
)

val ApusSubtleGradientLight = Brush.verticalGradient(
    colors = listOf(Color(0xFFFFFFFF), Color(0xFFF8F9FC))
)

val ApusSubtleGradientDark = Brush.verticalGradient(
    colors = listOf(Color(0xFF1A1A1A), Color(0xFF0E0E0E))
)
