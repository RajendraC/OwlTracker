package com.owl.tracker.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.owl.tracker.core.ShopKind

/** Line icons drawn from SVG paths, so the app needs no icon library. Tint them with Icon(tint = ...). */
object Ic {
    /** Each icon's SVG path and stroke, for the HTML report's category badges. Declared first: icon() fills it. */
    private val paths = HashMap<ImageVector, Pair<String, Float>>()
    private fun icon(path: String, stroke: Float = 1.9f): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
            .build()

    val home = icon("M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
    val list = icon("M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01")
    val wallet = icon("M4 7.5A2.5 2.5 0 0 1 6.5 5H18v3M4 7.5V18a2 2 0 0 0 2 2h14V9H6.5A2.5 2.5 0 0 1 4 7.5zM16 14.5h.01")
    val grid = icon("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z")
    val plus = icon("M12 5v14M5 12h14", 2.2f)
    val search = icon("M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14zM20 20l-4-4")
    val back = icon("M15 5l-7 7 7 7", 2f)
    val chevL = icon("M14.5 6 8.5 12l6 6", 2f)
    val chevR = icon("M9.5 6l6 6-6 6", 2f)
    val chevDown = icon("M6 9.5l6 6 6-6", 2f)
    val close = icon("M6 6l12 12M18 6 6 18", 2f)
    val check = icon("M5 12.5l4.5 4.5L19 7", 2.4f)
    val lock = icon("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3")
    val share = icon("M12 15V3M7.5 7.5 12 3l4.5 4.5M5 13v7h14v-7")
    val unlock = icon("M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 6.7-1.4M12 14.5v2")
    val finger = icon("M7.5 12a4.5 4.5 0 0 1 9 0v1.5M12 11.5v4.5M9.8 19c.5-1.5.7-3.2.7-5v-2a1.5 1.5 0 0 1 3 0v1.5M4.8 9.5a8 8 0 0 1 14.4 0M5.5 15c.2 1.2.6 2.3 1.1 3.3M16.4 16.5c-.2 1.2-.6 2.4-1.1 3.5", 1.7f)
    val message = icon("M4 5h16v11H9l-5 4z")
    val noNet = icon("M3 3l18 18M8.5 16.4a5 5 0 0 1 7 0M5 12.6a10 10 0 0 1 4.3-2.4M13.4 10a10 10 0 0 1 5.6 2.6M2 8.9A15 15 0 0 1 6.4 6M10.4 5.1A15 15 0 0 1 22 8.9M12 20h.01")
    val tag = icon("M3 12V4h8l9 9-8 8zM7.5 7.5h.01")
    val edit = icon("M4 20h4L19 9l-4-4L4 16zM14 6l4 4")
    val image = icon("M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 5M15.5 7.5a1.5 1.5 0 1 1 0 3 1.5 1.5 0 0 1 0-3z")
    val trash = icon("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13")
    val eye = icon("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6z")
    val eyeOff = icon("M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6.5 0 10 7 10 7a17 17 0 0 1-3.2 4M6.6 6.6A17 17 0 0 0 2 12s3.5 7 10 7a9.6 9.6 0 0 0 5.4-1.6M9.9 9.9a3 3 0 0 0 4.2 4.2")
    val alert = icon("M12 4 2.5 20h19zM12 10v4.5M12 17.5h.01", 2f)
    val jar = icon("M8 3h8M7 6h10M6 6l-1 3v10a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V9l-1-3M5 13h14")
    val bell = icon("M6 16V11a6 6 0 0 1 12 0v5l2 2H4zM10 21h4")
    val download = icon("M12 3v12M7 10l5 5 5-5M5 20h14", 2.1f)
    val refresh = icon("M20 11a8 8 0 0 0-14.5-4.5M4 4v4h4M4 13a8 8 0 0 0 14.5 4.5M20 20v-4h-4")
    val sparkle = icon("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8zM18.5 15.5l.7 1.8 1.8.7-1.8.7-.7 1.8-.7-1.8-1.8-.7 1.8-.7z", 1.6f)
    val moon = icon("M20 14.5A8 8 0 0 1 9.5 4 8 8 0 1 0 20 14.5z")
    val bulb = icon("M9 18h6M10 21h4M12 3a6 6 0 0 0-3.6 10.8c.7.6 1.1 1.3 1.1 2.2h5c0-.9.4-1.6 1.1-2.2A6 6 0 0 0 12 3z")
    val chart = icon("M4 20V10M10 20V4M16 20v-7M2 20h20")
    val sliders = icon("M4 6h9M17 6h3M4 12h3M11 12h9M4 18h11M19 18h1M15 4v4M9 10v4M17 16v4")
    val card = icon("M3 6h18v12H3zM3 10h18M7 15h3")
    val bank = icon("M3 9l9-5 9 5M5 10v8M9.5 10v8M14.5 10v8M19 10v8M3 20h18")
    val calendar = icon("M4 6h16v14H4zM4 10h16M8 3v5M16 3v5")
    val info = icon("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 11v5M12 8h.01")
    val shield = icon("M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6zM9 12l2 2 4-4")
    val filter = icon("M4 5h16l-6 7.5V19l-4 2v-8.5z")
    val database = icon("M4 6c0-1.7 3.6-3 8-3s8 1.3 8 3-3.6 3-8 3-8-1.3-8-3zM4 6v12c0 1.7 3.6 3 8 3s8-1.3 8-3V6M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3")
    val reset = icon("M4 12a8 8 0 1 0 2.3-5.7M4 4v4h4")
    val doc = icon("M6 3h9l4 4v14H6zM14 3v5h5M9 13h7M9 17h5")

    // Category icons
    private val categoryIcons: Map<String, ImageVector> = mapOf(
        "food" to icon("M7 3v8M5 3v5a2 2 0 0 0 4 0V3M7 11v10M17 3c-2 1-3 3.5-3 6.5V13h3M17 3v18"),
        "coffee" to icon("M5 9h11v5a5 5 0 0 1-5 5h-1a5 5 0 0 1-5-5zM16 10h1.5a2.5 2.5 0 0 1 0 5H16M8 3v3M11 3v3"),
        "groceries" to icon("M3 4h2l2.4 11h10.2L20 7H6.2M9 20h.01M17 20h.01"),
        "shopping" to icon("M5 8h14l-1 13H6zM9 8V6a3 3 0 0 1 6 0v2"),
        "transport" to icon("M5 16v-5l2-5h10l2 5v5M5 16h14M5 16v2.5M19 16v2.5M5 11h14M8 13.5h.01M16 13.5h.01"),
        "fuel" to icon("M4 21V5a2 2 0 0 1 2-2h6a2 2 0 0 1 2 2v16M3 21h12M4 10h10M14 8h2a2 2 0 0 1 2 2v6a1.5 1.5 0 0 0 3 0V8l-3-3"),
        "bills" to icon("M13 3 5 13h6l-1 8 8-10h-6z"),
        "recharge" to icon("M7 3h10v18H7zM11 18h2"),
        "entertainment" to icon("M4 7h16v3a2 2 0 0 0 0 4v3H4v-3a2 2 0 0 0 0-4zM14 7v10"),
        "health" to icon("M12 20s-7-4.4-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.6-7 10-7 10z"),
        "travel" to icon("M4 8h16v11H4zM9 8V5h6v3M9 8v11M15 8v11"),
        // A beach umbrella
        "holiday" to icon("M3 11a9 7 0 0 1 18 0zM12 4v1M12 11v8a2 2 0 0 1-4 0M3 21h18"),
        "education" to icon("M4 5h6a2 2 0 0 1 2 2v13a2 2 0 0 0-2-2H4zM20 5h-6a2 2 0 0 0-2 2v13a2 2 0 0 1 2-2h6z"),
        "rent" to icon("M4 11l8-6 8 6M6 9.5V20h12V9.5M10 20v-5h4v5"),
        "emi" to icon("M3 9l9-5 9 5M5 10v8M9.5 10v8M14.5 10v8M19 10v8M3 20h18"),
        "investments" to icon("M3 17l6-6 4 4 8-8M15 7h6v6"),
        "cash" to icon("M3 7h18v10H3zM12 9.5a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5zM6 10h.01M18 14h.01"),
        "transfer" to icon("M4 8h14l-3-3M20 16H6l3 3"),
        // 2.11, To get back: two hands meeting
        "handshake" to icon("M3 11l4-4 4 2 3-2 7 5M3 11l5 6 2-1 2 2 2-1 2 1 3-3M10 9l3 4M7 15l2-2M10 16l2-2"),
        "others" to icon("M6 12h.01M12 12h.01M18 12h.01", 2.6f),
        "income" to icon("M12 4v11M7 10l5 5 5-5M5 20h14"),
        "sports" to icon("M12 4a8 8 0 1 0 0 16 8 8 0 0 0 0-16zM12 4v16M4 12h16M7 6.3c2.2 3.2 2.2 8.2 0 11.4M17 6.3c-2.2 3.2-2.2 8.2 0 11.4"),
        "gift" to icon("M4 10h16v10H4zM3 7h18v3H3zM12 7v13M12 7c-1.5-3-5-3-5-1s3 1 5 1zM12 7c1.5-3 5-3 5-1s-3 1-5 1z"),
        "pet" to icon("M12 13c-3 0-5 2.5-5 4.5S9 20 12 20s5-.5 5-2.5S15 13 12 13zM6 9.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3zM18 9.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3zM9.5 5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3zM14.5 5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3z"),
        // The finer categories (1.8)
        "cabs" to icon("M5 11l1.6-4.2A2 2 0 0 1 8.5 5.5h7a2 2 0 0 1 1.9 1.3L19 11M3.5 11h17v5.5h-17zM6.5 16.5v2M17.5 16.5v2M10 3h4v2.5h-4zM7 13.75h.01M17 13.75h.01"),
        "metro" to icon("M7 3h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM5 11h14M9.5 8.5 11 6l1 2 1-2 1.5 2.5M8.5 14h.01M15.5 14h.01M8 17l-2.5 4M16 17l2.5 4"),
        "commute" to icon("M7 3h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM5 10h14M8.5 13.5h.01M15.5 13.5h.01M8 17l-2.5 4M16 17l2.5 4"),
        "car" to icon("M5 16v-5l2-5h10l2 5v5M5 16h14M5 16v2.5M19 16v2.5M5 11h14M8 13.5h.01M16 13.5h.01"),
        // 2.10, Tolls & FASTag: a toll booth with its barrier down
        "toll" to icon("M4 21V9h5v12M3 9h7M5.5 12h2M9 14h11.5M13 12.5v3M17 12.5v3M2.5 21h19"),
        "fashion" to icon("M8 3 3 6.5l2.5 4 2-1V21h9V9.5l2 1 2.5-4L16 3q-4 3.5-8 0z"),
        "electronics" to icon("M7.5 3h9Q18 3 18 4.5v15q0 1.5-1.5 1.5h-9Q6 21 6 19.5v-15Q6 3 7.5 3zM10.5 18h3"),
        "furniture" to icon("M5.5 11V8a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v3M3 13.5a2 2 0 0 1 4 0V15h10v-1.5a2 2 0 0 1 4 0V18H3zM5 18v2M19 18v2"),
        "beauty" to icon("M9 21h6v-8H9zM10 13V8.5L14 5v8M9 16.5h6"),
        "jewellery" to icon("M6 15a6 6 0 1 0 12 0a6 6 0 1 0-12 0M9 4.5 10.5 2.5h3L15 4.5 12 8z"),
        "delivery" to icon("M4.2 17.5a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0-4.6 0M15.2 17.5a2.3 2.3 0 1 0 4.6 0a2.3 2.3 0 1 0-4.6 0M8.8 17.5h6.4l-2-7.5H11M13.2 10H16l2 5.5M3 7h6v5H3z"),
        "kids" to icon("M5.6 6a2.4 2.4 0 1 0 4.8 0a2.4 2.4 0 1 0-4.8 0M14.6 8.5a1.9 1.9 0 1 0 3.8 0a1.9 1.9 0 1 0-3.8 0M4.5 21v-6.5a3.5 3.5 0 0 1 7 0V21M13.5 21v-5a3 3 0 0 1 6 0v5"),
        "school" to icon("M2.5 9 12 4.5 21.5 9 12 13.5zM6.5 11.2v4.3c1.5 1.4 3.5 2.1 5.5 2.1s4-.7 5.5-2.1v-4.3M21.5 9v5"),
        "kids_sports" to icon("M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0-17 0M12 8l3.3 2.4-1.3 3.9h-4l-1.3-3.9zM12 3.5V8M15.3 10.4l4.6-1.6M14 14.3l2.6 4M10 14.3l-2.6 4M8.7 10.4 4.1 8.8"),
        "baby" to icon("M9.5 2.5h5M10.3 2.5v3M13.7 2.5v3M8.5 5.5h7l.5 2.5v11a2.5 2.5 0 0 1-2.5 2.5h-3A2.5 2.5 0 0 1 8 19V8zM8.2 11h3M8.2 14.5h3"),
        "daycare" to icon("M3 11 12 3.5 21 11M5.5 9v11.5h13V9M10.4 12.6a1.6 1.6 0 1 0 3.2 0a1.6 1.6 0 1 0-3.2 0M9.5 20.5v-2.5a2.5 2.5 0 0 1 5 0v2.5"),
        "kids_health" to icon("M12 20.5S3.5 15.5 3.5 9.5A4.5 4.5 0 0 1 12 7a4.5 4.5 0 0 1 8.5 2.5c0 6-8.5 11-8.5 11zM12 10.5v5M9.5 13h5"),
        "kids_clothes" to icon("M8.5 3.5 4 6.5l2 3.2 1.5-.9V15l2 2v3.5h5V17l2-2V8.8l1.5.9 2-3.2-4.5-3c-.7 1.5-2 2.3-3.5 2.3S9.2 5 8.5 3.5z"),
        "toys" to icon("M4.8 6a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0-4.4 0M14.8 6a2.2 2.2 0 1 0 4.4 0a2.2 2.2 0 1 0-4.4 0M7 10a5 5 0 1 0 10 0a5 5 0 1 0-10 0M8.3 13.6C6.6 14.6 6 16 6 17.5 6 19.7 8.5 21 12 21s6-1.3 6-3.5c0-1.5-.6-2.9-2.3-3.9"),
        "utilities" to icon("M12 3c-3 4-5 6.8-5 9.5a5 5 0 0 0 10 0C17 9.8 15 7 12 3zM12.8 10l-2.3 3.2h2.2l-1 3"),
        "subscriptions" to icon("M2.5 4.5h19v13h-19zM8 21h8M10.2 8.3v5.4l4.6-2.7z"),
        "home_help" to icon("M16 2.5l-3.6 8M8 11h8.5l1.8 10H6.2zM10 15v6M14 15v6"),
        "insurance" to icon("M12 3l8 3v6c0 4.5-3.4 8.3-8 9-4.6-.7-8-4.5-8-9V6zM9 12l2 2 4-4"),
        "medicines" to icon("M10.6 4.4a4 4 0 0 1 5.66 5.66l-6.86 6.86a4 4 0 0 1-5.66-5.66zM7.2 7.8l5.66 5.66"),
        "doctor" to icon("M6 3.5V9a4 4 0 0 0 8 0V3.5M10 13v2.5a4 4 0 0 0 8 0V14M16 12a2 2 0 1 0 4 0a2 2 0 1 0-4 0"),
        "fun" to icon("M12 3l2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z"),
        "temple" to icon("M12 2.5v2M8 9l4-4.5L16 9M5.5 9h13M6.5 9v11M17.5 9v11M10 20v-5h4v5M4 20.5h16"),
        "tag" to tag,
        "bank" to bank,
        "card" to card,
        "wallet" to wallet,
    )

    val categoryChoices = listOf(
        "tag", "food", "coffee", "delivery", "groceries", "shopping", "fashion", "electronics", "furniture", "beauty", "jewellery",
        "transport", "cabs", "commute", "metro", "car", "fuel", "toll", "kids", "baby", "daycare", "school", "kids_sports", "kids_health", "toys", "kids_clothes", "bills", "utilities", "recharge",
        "subscriptions", "home_help", "insurance", "health", "medicines", "doctor", "entertainment", "sports", "travel",
        "holiday", "education", "fun", "rent", "emi", "investments", "cash", "gift", "temple", "pet", "others",
    )

    val colorChoices = listOf(
        0xFFD9622BL, 0xFF3F8A3AL, 0xFF7552C4L, 0xFF2A6FB5L, 0xFF9E740CL,
        0xFFC23F73L, 0xFF1F8F86L, 0xFF6B7D3AL, 0xFF8A5A44L, 0xFF5E7480L,
    )

    fun forCategory(key: String): ImageVector = categoryIcons[key] ?: categoryIcons.getValue("others")

    /** A category's badge as an SVG (white line icon on a circle of [color], "#rrggbb"), for the HTML report. */
    fun badgeSvg(key: String?, color: String): String {
        val (path, stroke) = paths[forCategory(key ?: "others")] ?: return ""
        return "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'><circle cx='12' cy='12' r='12' fill='$color'/>" +
            "<g transform='translate(5.5 5.5) scale(0.54)'><path d='$path' fill='none' stroke='#fff' stroke-width='$stroke' stroke-linecap='round' stroke-linejoin='round'/></g></svg>"
    }

    // Shops with no app, by the kind of shop their name says (see ShopKinds)
    private val jeweller = icon("M6 15a6 6 0 1 0 12 0a6 6 0 1 0-12 0M9 4.5 10.5 2.5h3L15 4.5 12 8z")
    private val clothes = icon("M8 3 3 6.5l2.5 4 2-1V21h9V9.5l2 1 2.5-4L16 3q-4 3.5-8 0z")
    private val books = icon("M3 5.5q4.5-1.5 9 1 4.5-2.5 9-1V19q-4.5-1.5-9 1-4.5-2.5-9-1zM12 6.5V20")
    private val pharmacy = icon("M10.6 4.4a4 4 0 0 1 5.66 5.66l-6.86 6.86a4 4 0 0 1-5.66-5.66zM7.2 7.8l5.66 5.66")
    private val glasses = icon("M3 14a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0M14 14a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0-7 0M10 13.5q2-1.5 4 0M3.2 13 5 7M20.8 13 19 7")
    private val cake = icon("M4 20h16v-7.5H4zM4 16q4 2 8 0t8 0M12 12.5v-4M12 6.5v-1")
    private val scissors = icon("M3.5 17a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M15.5 17a2.5 2.5 0 1 0 5 0a2.5 2.5 0 1 0-5 0M7.8 15.3 18 4M16.2 15.3 6 4")
    private val phone = icon("M7.5 3h9Q18 3 18 4.5v15q0 1.5-1.5 1.5h-9Q6 21 6 19.5v-15Q6 3 7.5 3zM10.5 18h3")
    private val wrench = icon("M15 3.5a4.5 4.5 0 0 0-4.3 5.8L3.8 16.2a2.1 2.1 0 0 0 3 3l6.9-6.9A4.5 4.5 0 0 0 19.5 9l-2.7 2.7-2.6-.8-.8-2.6L16.1 5.6A4.5 4.5 0 0 0 15 3.5z")
    private val clinic = icon("M4 4h16v16H4zM12 8v8M8 12h8")

    fun forShop(kind: ShopKind): ImageVector = when (kind) {
        ShopKind.JEWELLERY -> jeweller
        ShopKind.CLOTHING -> clothes
        ShopKind.BOOKS -> books
        ShopKind.PHARMACY -> pharmacy
        ShopKind.OPTICALS -> glasses
        ShopKind.BAKERY -> cake
        ShopKind.SALON -> scissors
        ShopKind.MOBILES -> phone
        ShopKind.HARDWARE -> wrench
        ShopKind.CLINIC -> clinic
    }
}
