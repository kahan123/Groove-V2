package com.groove.music.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * Groove's icon set, converted 1:1 from the design canvas sprite (24-unit grid, 1.8 stroke,
 * round caps). Tint them like any icon; [Google] keeps its own colours (use Color.Unspecified).
 * Generated from the canvas; edit the canvas and regenerate rather than hand-editing paths.
 */
object GrooveIcons {
    val Play: ImageVector by lazy {
        icon("Play", 24f, 24f) {
            filled("M7 4.5v15l12.5-7.5z")
        }
    }

    val Pause: ImageVector by lazy {
        icon("Pause", 24f, 24f) {
            filled("M7.2,4.5h1.6a1.2,1.2 0 0 1 1.2,1.2v12.6a1.2,1.2 0 0 1 -1.2,1.2h-1.6a1.2,1.2 0 0 1 -1.2,-1.2v-12.6a1.2,1.2 0 0 1 1.2,-1.2Z")
            filled("M15.2,4.5h1.6a1.2,1.2 0 0 1 1.2,1.2v12.6a1.2,1.2 0 0 1 -1.2,1.2h-1.6a1.2,1.2 0 0 1 -1.2,-1.2v-12.6a1.2,1.2 0 0 1 1.2,-1.2Z")
        }
    }

    val Next: ImageVector by lazy {
        icon("Next", 24f, 24f) {
            filled("M5 5v14l10-7z")
            stroked("M19 5v14")
        }
    }

    val Previous: ImageVector by lazy {
        icon("Previous", 24f, 24f) {
            filled("M19 5v14L9 12z")
            stroked("M5 5v14")
        }
    }

    val Shuffle: ImageVector by lazy {
        icon("Shuffle", 24f, 24f) {
            stroked("M16 3h5v5M4 20 21 3M21 16v5h-5M15 15l6 6M4 4l5 5")
        }
    }

    val Repeat: ImageVector by lazy {
        icon("Repeat", 24f, 24f) {
            stroked("m17 2 4 4-4 4M3 11v-1a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v1a4 4 0 0 1-4 4H3")
        }
    }

    val Heart: ImageVector by lazy {
        icon("Heart", 24f, 24f) {
            stroked("M12 20.5 4.6 13.2A5 5 0 0 1 12 6.6a5 5 0 0 1 7.4 6.6z")
        }
    }

    val ThumbDown: ImageVector by lazy {
        icon("ThumbDown", 24f, 24f) {
            stroked("M17 14V2M9 18.1 10 14H4.2a2 2 0 0 1-1.9-2.6l2.3-8A2 2 0 0 1 6.5 2H20a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-2.8a2 2 0 0 0-1.8 1.1L12 22a3.1 3.1 0 0 1-3-3.9Z")
        }
    }

    val Search: ImageVector by lazy {
        icon("Search", 24f, 24f) {
            stroked("M4.0,11.0a7.0,7.0 0 1,0 14.0,0a7.0,7.0 0 1,0 -14.0,0Z")
            stroked("m21 21-4.3-4.3")
        }
    }

    val Equalizer: ImageVector by lazy {
        icon("Equalizer", 24f, 24f) {
            stroked("M4 21v-7M4 10V3M12 21v-9M12 8V3M20 21v-5M20 12V3M1 14h6M9 8h6M17 16h6")
        }
    }

    val More: ImageVector by lazy {
        icon("More", 24f, 24f) {
            filled("M3.6,12.0a1.4,1.4 0 1,0 2.8,0a1.4,1.4 0 1,0 -2.8,0Z")
            filled("M10.6,12.0a1.4,1.4 0 1,0 2.8,0a1.4,1.4 0 1,0 -2.8,0Z")
            filled("M17.6,12.0a1.4,1.4 0 1,0 2.8,0a1.4,1.4 0 1,0 -2.8,0Z")
        }
    }

    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown", 24f, 24f) {
            stroked("m6 9 6 6 6-6")
        }
    }

    val ChevronUp: ImageVector by lazy {
        icon("ChevronUp", 24f, 24f) {
            stroked("m6 15 6-6 6 6")
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight", 24f, 24f) {
            stroked("m9 6 6 6-6 6")
        }
    }

    val ChevronLeft: ImageVector by lazy {
        icon("ChevronLeft", 24f, 24f) {
            stroked("m15 6-6 6 6 6")
        }
    }

    val Home: ImageVector by lazy {
        icon("Home", 24f, 24f) {
            stroked("M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z")
        }
    }

    val Explore: ImageVector by lazy {
        icon("Explore", 24f, 24f) {
            stroked("M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0Z")
            stroked("m15.5 8.5-2 5-5 2 2-5z")
        }
    }

    val Library: ImageVector by lazy {
        icon("Library", 24f, 24f) {
            stroked("M4 4v16M9 4v16M14 4l5 16")
        }
    }

    val Download: ImageVector by lazy {
        icon("Download", 24f, 24f) {
            stroked("M12 3v12M7 10l5 5 5-5M5 21h14")
        }
    }

    val Upload: ImageVector by lazy {
        icon("Upload", 24f, 24f) {
            stroked("M12 21V9M7 14l5-5 5 5M5 3h14")
        }
    }

    val Link: ImageVector by lazy {
        icon("Link", 24f, 24f) {
            stroked("M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7")
            stroked("M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7")
        }
    }

    val Add: ImageVector by lazy {
        icon("Add", 24f, 24f) {
            stroked("M12 5v14M5 12h14")
        }
    }

    val Moon: ImageVector by lazy {
        icon("Moon", 24f, 24f) {
            stroked("M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5Z")
        }
    }

    val Mic: ImageVector by lazy {
        icon("Mic", 24f, 24f) {
            stroked("M12.0,2.0h0.0a3.0,3.0 0 0 1 3.0,3.0v6.0a3.0,3.0 0 0 1 -3.0,3.0h-0.0a3.0,3.0 0 0 1 -3.0,-3.0v-6.0a3.0,3.0 0 0 1 3.0,-3.0Z")
            stroked("M5 11a7 7 0 0 0 14 0M12 18v4")
        }
    }

    val Close: ImageVector by lazy {
        icon("Close", 24f, 24f) {
            stroked("M18 6 6 18M6 6l12 12")
        }
    }

    val Check: ImageVector by lazy {
        icon("Check", 24f, 24f) {
            stroked("m5 12 5 5 9-10")
        }
    }

    val Share: ImageVector by lazy {
        icon("Share", 24f, 24f) {
            stroked("M15.0,5.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0Z")
            stroked("M3.0,12.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0Z")
            stroked("M15.0,19.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0Z")
            stroked("m8.6 13.5 6.8 4M15.4 6.5l-6.8 4")
        }
    }

    val Refresh: ImageVector by lazy {
        icon("Refresh", 24f, 24f) {
            stroked("M21 12a9 9 0 0 1-15.5 6.3L3 16M3 12a9 9 0 0 1 15.5-6.3L21 8M21 3v5h-5M3 21v-5h5")
        }
    }

    val Queue: ImageVector by lazy {
        icon("Queue", 24f, 24f) {
            stroked("M3 6h13M3 12h13M3 18h9M19 14v7M15.5 17.5h7")
        }
    }

    val Users: ImageVector by lazy {
        icon("Users", 24f, 24f) {
            stroked("M5.0,8.0a4.0,4.0 0 1,0 8.0,0a4.0,4.0 0 1,0 -8.0,0Z")
            stroked("M2 21a7 7 0 0 1 14 0M16 3.5a4 4 0 0 1 0 8M22 21a7 7 0 0 0-4-6.3")
        }
    }

    val User: ImageVector by lazy {
        icon("User", 24f, 24f) {
            stroked("M8.0,8.0a4.0,4.0 0 1,0 8.0,0a4.0,4.0 0 1,0 -8.0,0Z")
            stroked("M4 21a8 8 0 0 1 16 0")
        }
    }

    val Radio: ImageVector by lazy {
        icon("Radio", 24f, 24f) {
            stroked("M10.0,12.0a2.0,2.0 0 1,0 4.0,0a2.0,2.0 0 1,0 -4.0,0Z")
            stroked("M16.2 7.8a6 6 0 0 1 0 8.4M7.8 16.2a6 6 0 0 1 0-8.4M19.1 4.9a10 10 0 0 1 0 14.2M4.9 19.1a10 10 0 0 1 0-14.2")
        }
    }

    val Eye: ImageVector by lazy {
        icon("Eye", 24f, 24f) {
            stroked("M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12Z")
            stroked("M9.0,12.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0Z")
        }
    }

    val Lock: ImageVector by lazy {
        icon("Lock", 24f, 24f) {
            stroked("M6.0,11.0h12.0a2.0,2.0 0 0 1 2.0,2.0v6.0a2.0,2.0 0 0 1 -2.0,2.0h-12.0a2.0,2.0 0 0 1 -2.0,-2.0v-6.0a2.0,2.0 0 0 1 2.0,-2.0Z")
            stroked("M8 11V7a4 4 0 0 1 8 0v4")
        }
    }

    val Mail: ImageVector by lazy {
        icon("Mail", 24f, 24f) {
            stroked("M5.0,5.0h14.0a2.0,2.0 0 0 1 2.0,2.0v10.0a2.0,2.0 0 0 1 -2.0,2.0h-14.0a2.0,2.0 0 0 1 -2.0,-2.0v-10.0a2.0,2.0 0 0 1 2.0,-2.0Z")
            stroked("m3 7 9 6 9-6")
        }
    }

    val Folder: ImageVector by lazy {
        icon("Folder", 24f, 24f) {
            stroked("M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
        }
    }

    val Grid: ImageVector by lazy {
        icon("Grid", 24f, 24f) {
            stroked("M5.0,3.0h3.0a2.0,2.0 0 0 1 2.0,2.0v3.0a2.0,2.0 0 0 1 -2.0,2.0h-3.0a2.0,2.0 0 0 1 -2.0,-2.0v-3.0a2.0,2.0 0 0 1 2.0,-2.0Z")
            stroked("M16.0,3.0h3.0a2.0,2.0 0 0 1 2.0,2.0v3.0a2.0,2.0 0 0 1 -2.0,2.0h-3.0a2.0,2.0 0 0 1 -2.0,-2.0v-3.0a2.0,2.0 0 0 1 2.0,-2.0Z")
            stroked("M5.0,14.0h3.0a2.0,2.0 0 0 1 2.0,2.0v3.0a2.0,2.0 0 0 1 -2.0,2.0h-3.0a2.0,2.0 0 0 1 -2.0,-2.0v-3.0a2.0,2.0 0 0 1 2.0,-2.0Z")
            stroked("M16.0,14.0h3.0a2.0,2.0 0 0 1 2.0,2.0v3.0a2.0,2.0 0 0 1 -2.0,2.0h-3.0a2.0,2.0 0 0 1 -2.0,-2.0v-3.0a2.0,2.0 0 0 1 2.0,-2.0Z")
        }
    }

    val ListView: ImageVector by lazy {
        icon("ListView", 24f, 24f) {
            stroked("M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01")
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings", 24f, 24f) {
            stroked("M9.0,12.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0Z")
            stroked("M12 2v3M12 19v3M4.9 4.9 7 7M17 17l2.1 2.1M2 12h3M19 12h3M4.9 19.1 7 17M17 7l2.1-2.1")
        }
    }

    val Shield: ImageVector by lazy {
        icon("Shield", 24f, 24f) {
            stroked("M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z")
        }
    }

    val Megaphone: ImageVector by lazy {
        icon("Megaphone", 24f, 24f) {
            stroked("m3 11 15-6v14L3 13z")
            stroked("M7 13.5V18a2 2 0 0 0 4 0v-3")
        }
    }

    val Timer: ImageVector by lazy {
        icon("Timer", 24f, 24f) {
            stroked("M4.0,13.0a8.0,8.0 0 1,0 16.0,0a8.0,8.0 0 1,0 -16.0,0Z")
            stroked("M12 9v4l2 2M9 2h6")
        }
    }

    val Alarm: ImageVector by lazy {
        icon("Alarm", 24f, 24f) {
            stroked("M4.0,13.0a8.0,8.0 0 1,0 16.0,0a8.0,8.0 0 1,0 -16.0,0Z")
            stroked("M12 9v4l2 2M5 3 2 6M22 6l-3-3")
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash", 24f, 24f) {
            stroked("M3 6h18M8 6V4h8v2M6 6l1 15h10l1-15")
        }
    }

    val Edit: ImageVector by lazy {
        icon("Edit", 24f, 24f) {
            stroked("M17 3l4 4L8 20H4v-4z")
        }
    }

    val Vinyl: ImageVector by lazy {
        icon("Vinyl", 24f, 24f) {
            stroked("M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0Z")
            stroked("M9.5,12.0a2.5,2.5 0 1,0 5.0,0a2.5,2.5 0 1,0 -5.0,0Z")
        }
    }

    val Image: ImageVector by lazy {
        icon("Image", 24f, 24f) {
            stroked("M7.0,3.0h10.0a4.0,4.0 0 0 1 4.0,4.0v10.0a4.0,4.0 0 0 1 -4.0,4.0h-10.0a4.0,4.0 0 0 1 -4.0,-4.0v-10.0a4.0,4.0 0 0 1 4.0,-4.0Z")
            stroked("M7.0,9.0a2.0,2.0 0 1,0 4.0,0a2.0,2.0 0 1,0 -4.0,0Z")
            stroked("m21 15-5-5L5 21")
        }
    }

    val Lyrics: ImageVector by lazy {
        icon("Lyrics", 24f, 24f) {
            stroked("M4 6h16M4 11h16M4 16h10")
        }
    }

    val Translate: ImageVector by lazy {
        icon("Translate", 24f, 24f) {
            stroked("M4 5h8M8 3v2M6 5c0 4 3 7 6 8M10 5c0 3-2 6-6 8M13 21l4-10 4 10M14.5 17h5")
        }
    }

    val WifiOff: ImageVector by lazy {
        icon("WifiOff", 24f, 24f) {
            stroked("M2 2l20 20M8.5 16.5a5 5 0 0 1 7 0M5 13a10 10 0 0 1 5-2.8M19 13a10 10 0 0 0-2-1.6M2 8.8a15 15 0 0 1 4.2-2.6M22 8.8A15 15 0 0 0 11 5M12 20h.01")
        }
    }

    val WinMinimize: ImageVector by lazy {
        icon("WinMinimize", 24f, 24f) {
            stroked("M5 12h14")
        }
    }

    val WinMaximize: ImageVector by lazy {
        icon("WinMaximize", 24f, 24f) {
            stroked("M7.5,5.0h9.0a2.5,2.5 0 0 1 2.5,2.5v9.0a2.5,2.5 0 0 1 -2.5,2.5h-9.0a2.5,2.5 0 0 1 -2.5,-2.5v-9.0a2.5,2.5 0 0 1 2.5,-2.5Z")
        }
    }

    val Phone: ImageVector by lazy {
        icon("Phone", 24f, 24f) {
            stroked("M9.0,2.0h6.0a3.0,3.0 0 0 1 3.0,3.0v14.0a3.0,3.0 0 0 1 -3.0,3.0h-6.0a3.0,3.0 0 0 1 -3.0,-3.0v-14.0a3.0,3.0 0 0 1 3.0,-3.0Z")
            stroked("M11 18h2")
        }
    }

    val Desktop: ImageVector by lazy {
        icon("Desktop", 24f, 24f) {
            stroked("M4.0,4.0h16.0a2.0,2.0 0 0 1 2.0,2.0v9.0a2.0,2.0 0 0 1 -2.0,2.0h-16.0a2.0,2.0 0 0 1 -2.0,-2.0v-9.0a2.0,2.0 0 0 1 2.0,-2.0Z")
            stroked("M8 21h8M12 17v4")
        }
    }

    val Activity: ImageVector by lazy {
        icon("Activity", 24f, 24f) {
            stroked("M3 12h4l3-8 4 16 3-8h4")
        }
    }

    val History: ImageVector by lazy {
        icon("History", 24f, 24f) {
            stroked("M3 12a9 9 0 1 0 3-6.7L3 8")
            stroked("M3 3v5h5M12 7v5l3 2")
        }
    }

    val Chat: ImageVector by lazy {
        icon("Chat", 24f, 24f) {
            stroked("M4 5.5A2.5 2.5 0 0 1 6.5 3h11A2.5 2.5 0 0 1 20 5.5v8a2.5 2.5 0 0 1-2.5 2.5H10l-5 4v-4.2A2.5 2.5 0 0 1 4 13.5z")
            stroked("M8.5 9.5h7M8.5 12.5h4")
        }
    }

    val Sparkle: ImageVector by lazy {
        icon("Sparkle", 24f, 24f) {
            stroked("M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z")
            stroked("M19 16v4M17 18h4")
        }
    }

    val SignOut: ImageVector by lazy {
        icon("SignOut", 24f, 24f) {
            stroked("M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4M16 17l5-5-5-5M21 12H9")
        }
    }

    val Cloud: ImageVector by lazy {
        icon("Cloud", 24f, 24f) {
            stroked("M7 18a5 5 0 1 1 .9-9.9A6 6 0 0 1 19 10a4 4 0 0 1-1 8z")
        }
    }

    val Volume: ImageVector by lazy {
        icon("Volume", 24f, 24f) {
            stroked("M11 5 6 9H3v6h3l5 4z")
            stroked("M15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14")
        }
    }

    val Pin: ImageVector by lazy {
        icon("Pin", 24f, 24f) {
            stroked("M12 17v5M8 3h8l-1 6 3 4H6l3-4z")
        }
    }

    val Copy: ImageVector by lazy {
        icon("Copy", 24f, 24f) {
            stroked("M11.0,8.0h7.0a3.0,3.0 0 0 1 3.0,3.0v7.0a3.0,3.0 0 0 1 -3.0,3.0h-7.0a3.0,3.0 0 0 1 -3.0,-3.0v-7.0a3.0,3.0 0 0 1 3.0,-3.0Z")
            stroked("M16 8V5a2 2 0 0 0-2-2H5a2 2 0 0 0-2 2v9a2 2 0 0 0 2 2h3")
        }
    }

    val Sort: ImageVector by lazy {
        icon("Sort", 24f, 24f) {
            stroked("M3 6h12M3 12h8M3 18h4M17 4v16M14 17l3 3 3-3")
        }
    }

    val Music: ImageVector by lazy {
        icon("Music", 24f, 24f) {
            stroked("M9 18V5l11-2v13")
            stroked("M3.0,18.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0Z")
            stroked("M14.0,16.0a3.0,3.0 0 1,0 6.0,0a3.0,3.0 0 1,0 -6.0,0Z")
        }
    }

    val Bolt: ImageVector by lazy {
        icon("Bolt", 24f, 24f) {
            stroked("M13 2 4.5 13.5H11L10 22l8.5-11.5H12z")
        }
    }

    val Star: ImageVector by lazy {
        icon("Star", 24f, 24f) {
            stroked("m12 3 2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z")
        }
    }

    val Wave: ImageVector by lazy {
        icon("Wave", 24f, 24f) {
            stroked("M2 12h2M6 8v8M10 4v16M14 7v10M18 10v4M22 12h0")
        }
    }

    val Drag: ImageVector by lazy {
        icon("Drag", 24f, 24f) {
            stroked("M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01", 3.2f)
        }
    }

    val Skip: ImageVector by lazy {
        icon("Skip", 24f, 24f) {
            stroked("M5 5v14l8-7zM13 5v14l8-7z")
        }
    }

    val Globe: ImageVector by lazy {
        icon("Globe", 24f, 24f) {
            stroked("M3.0,12.0a9.0,9.0 0 1,0 18.0,0a9.0,9.0 0 1,0 -18.0,0Z")
            stroked("M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18")
        }
    }

    val Google: ImageVector by lazy {
        icon("Google", 48f, 48f) {
            filled("M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z", Color(0xFFEA4335))
            filled("M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z", Color(0xFF4285F4))
            filled("M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z", Color(0xFFFBBC05))
            filled("M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z", Color(0xFF34A853))
        }
    }
}

private class IconBuilderScope(val builder: ImageVector.Builder) {
    fun stroked(path: String, width: Float = 1.8f) {
        builder.addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    fun filled(path: String, color: Color = Color.Black) {
        builder.addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            fill = SolidColor(color),
        )
    }
}

private fun icon(name: String, vw: Float, vh: Float, block: IconBuilderScope.() -> Unit): ImageVector {
    val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = vw, viewportHeight = vh)
    IconBuilderScope(b).block()
    return b.build()
}
