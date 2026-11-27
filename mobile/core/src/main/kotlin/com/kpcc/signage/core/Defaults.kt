package com.kpcc.signage.core

import kotlinx.serialization.json.JsonObject

/** Defaults and option lists copied from the web admin (playlists.js, media.js, music.js, clocks.js…). */
object DesignDefaults {
    val qr: JsonObject = obj(
        "enabled" to false, "kind" to "contact", "url" to "", "text" to "", "name" to "", "org" to "", "phone" to "",
        "email" to "", "website" to "", "address" to "", "ssid" to "", "password" to "", "security" to "WPA",
        "hidden" to false, "wa_phone" to "", "wa_message" to "", "caption" to "",
        "placement" to "zone", "zone_pos" to "bottom", "column_side" to "right", "position" to "br",
        "size" to 0.18, "style" to "auto", "opacity" to 0.85, "hide_on_full" to true,
    )
    val design: JsonObject = obj(
        "layout" to "full",
        "side" to obj("position" to "right", "size" to 0.26, "mode" to "ads", "media_ids" to emptyList<Int>(), "seconds" to 8,
            "fit" to "cover", "clock_board_id" to null, "title" to "", "text" to ""),
        "bar" to obj("size" to 0.09, "label" to "NEWS", "text" to "", "speed" to 1, "show_clock" to true, "style" to "accent"),
        "logo" to obj("media_id" to null, "position" to "tr", "size" to 0.09, "opacity" to 0.92),
        "qr" to qr,
    )
    val music: JsonObject = obj("enabled" to false, "tracks" to emptyList<Any>(), "volume" to 0.6, "shuffle" to false,
        "duck" to true, "player_position" to "bl")

    fun mergeDesign(d: JsonObject?): JsonObject = deepMerge(design, d)
}

object Options {
    val TRANSITIONS = listOf("" to "Default", "fade" to "Fade", "crossfade" to "Crossfade", "slide-left" to "Slide left",
        "slide-up" to "Slide up", "zoom" to "Zoom", "blur" to "Blur", "none" to "Cut (none)")
    val FITS = listOf("" to "Screen default", "contain" to "Contain — show whole image", "cover" to "Cover — fill, may crop",
        "stretch" to "Stretch — fill, may distort")
    val CATEGORIES = listOf("images" to "Images", "videos" to "Videos", "banners" to "Banners", "backgrounds" to "Backgrounds", "audio" to "Audio / music")
    val LAYOUTS = listOf(Triple("full", "Full screen", "Content uses the whole screen"), Triple("side", "Side panel", "Content + ads / clock panel"),
        Triple("bar", "Ticker", "Content + scrolling news bar"), Triple("lband", "L-band", "Panel + ticker, like TV news"))
    val QR_KINDS = listOf("link" to "Link", "text" to "Text", "contact" to "Contact", "wifi" to "Wi-Fi", "whatsapp" to "WhatsApp")
    val CORNERS = listOf("tl" to "↖ Top left", "tr" to "↗ Top right", "bl" to "↙ Bottom left", "br" to "↘ Bottom right")
    val DURATIONS = listOf("15" to "15 minutes", "30" to "30 minutes", "60" to "1 hour", "120" to "2 hours", "240" to "4 hours", "" to "Until I switch back")
    val CLOCK_LAYOUTS = listOf("grid" to "Cards grid", "hero" to "Headquarters focus", "list" to "Departure-board list", "analog" to "Analog dials")
    val DATE_FORMATS = listOf("long" to "Monday, 24 November 2026", "medium" to "Mon, 24 Nov 2026", "short" to "24/11/2026",
        "us" to "Mon, 11/24/2026", "iso" to "2026-11-24", "none" to "Don't show date")
    val CLOCK_THEMES = listOf("elegant-clock" to "Elegant (gold on black)", "corporate-dark" to "Corporate dark", "premium-light" to "Premium light",
        "minimal-black" to "Minimal black", "modern-gradient" to "Modern gradient", "inherit" to "Same as screen theme")
    val GRADIENTS = listOf("aurora" to "Aurora", "midnight" to "Midnight", "ocean" to "Ocean", "sunset" to "Sunset", "graphite" to "Graphite", "ivory" to "Ivory")
    val SCREEN_THEMES = listOf("corporate-dark" to "Corporate dark", "premium-light" to "Premium light", "minimal-black" to "Minimal black",
        "modern-gradient" to "Modern gradient", "elegant-clock" to "Elegant")
    val ORIENT = listOf("normal" to "Landscape", "90" to "Portrait (rotated left)", "270" to "Portrait (rotated right)", "180" to "Landscape (flipped)")
}

/** Builds the text encoded in a QR code — byte-for-byte the same as static/shared/qr.js qrPayload(). */
object QrPayload {
    private fun vEsc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace(Regex("([,;])"), "\\\\$1")
    private fun wEsc(s: String) = s.replace(Regex("([\\\\;,:\"])"), "\\\\$1")
    fun of(q: JsonObject): String = when (q.s("kind")) {
        "text" -> q.s("text")
        "contact" -> buildList {
            add("BEGIN:VCARD"); add("VERSION:3.0"); add("FN:${vEsc(q.s("name"))}")
            if (q.s("org").isNotEmpty()) add("ORG:${vEsc(q.s("org"))}")
            if (q.s("phone").isNotEmpty()) add("TEL;TYPE=WORK,VOICE:${vEsc(q.s("phone"))}")
            if (q.s("email").isNotEmpty()) add("EMAIL;TYPE=WORK:${vEsc(q.s("email"))}")
            if (q.s("website").isNotEmpty()) add("URL:${vEsc(q.s("website"))}")
            if (q.s("address").isNotEmpty()) add("ADR;TYPE=WORK:;;${vEsc(q.s("address"))};;;;")
            add("END:VCARD")
        }.joinToString("\n")
        "wifi" -> {
            val sec = q.s("security").ifEmpty { "WPA" }
            "WIFI:T:${if (sec == "nopass") "nopass" else sec};S:${wEsc(q.s("ssid"))};" +
                (if (sec == "nopass") "" else "P:${wEsc(q.s("password"))};") + (if (q.b("hidden")) "H:true;" else "") + ";"
        }
        "whatsapp" -> {
            val n = q.s("wa_phone").filter { it.isDigit() }
            val m = q.s("wa_message")
            "https://wa.me/$n" + if (m.isNotEmpty()) "?text=" + encodeURIComponent(m) else ""
        }
        else -> {
            val u = q.s("url").trim()
            if (u.isNotEmpty() && !Regex("^[a-z][a-z0-9+.-]*:", RegexOption.IGNORE_CASE).containsMatchIn(u)) "https://$u" else u
        }
    }

    fun defaultCaption(kind: String) = mapOf("link" to "Scan to visit", "text" to "Scan to read", "contact" to "Scan to save our contact",
        "wifi" to "Scan to join our Wi-Fi", "whatsapp" to "Chat with us on WhatsApp")[kind] ?: "Scan me"

    private fun encodeURIComponent(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
        .replace("+", "%20").replace("%21", "!").replace("%27", "'").replace("%28", "(").replace("%29", ")").replace("%7E", "~")
}
