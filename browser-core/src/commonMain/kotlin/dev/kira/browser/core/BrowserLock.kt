package dev.kira.browser.core

/** Reentrant mutual-exclusion lock for common browser code (JVM monitor / iOS NSRecursiveLock). */
expect class BrowserLock() {
    fun <T> withLock(block: () -> T): T
}
