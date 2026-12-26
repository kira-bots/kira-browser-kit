package dev.kira.browser.local

import dev.kira.browser.core.*


/** Desktop relies on Tier 2 (`kira-daemon`) rather than an embedded on-device WebView. */
object DesktopLiveBrowser : BrowserSessionPort by BrowserSessionPort.Unsupported

fun desktopLiveBrowser(): BrowserSessionPort = BrowserSessionPort.Unsupported
